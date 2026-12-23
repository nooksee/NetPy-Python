package org.netbeans.modules.python.testrunner;

import com.google.gson.Gson;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.gsf.testrunner.api.Status;
import org.netbeans.modules.gsf.testrunner.api.TestSession;
import org.netbeans.modules.gsf.testrunner.api.Testcase;
import org.netbeans.modules.gsf.testrunner.ui.api.Manager;
import org.netbeans.modules.python.PythonUtility;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.text.Line;

import static org.junit.Assert.*;

public class PythonPytestResultsTest {
    @Rule public final TestRuntime.IsolatedServices syntheticServices = new TestRuntime.IsolatedServices(true);
    @Rule public final TemporaryFolder files = new TemporaryFolder();
    private static final String TOKEN = "invented-run";
    private static final String MARKER = "%PYTEST-" + TOKEN + "% ";
    private static final String A = "/invented/test with spaces.py";
    private static final String B = "/invented/test_b.py";
    private final List<String> seen = new ArrayList<>();
    private static final Gson JSON = new Gson();
    private TestSession session;
    private PythonPytestResults reader;

    private void setup(int version, boolean capture) {
        session = new TestSession("synthetic pytest", syntheticServices.keepProject(PythonUnittestResultsTest.project()),
                TestSession.SessionType.TEST);
        reader = new PythonPytestResults(TOKEN, session, Manager.getInstance(), seen::add);
        accept(Map.of("type", "start", "version", version, "pytest", "synthetic",
                "capture", capture, "interpreter", "/invented/python"));
    }

    private void accept(Map<String, Object> record) {
        assertEquals(List.of(), reader.convert(MARKER + JSON.toJson(record)));
    }

    private void begin(String path, String id, int line) {
        accept(Map.of("type", "begin", "file", path, "line", line, "nodeid", id));
    }

    private void result(String path, String id, int line, String status, String message,
            List<?> failures, String output) {
        var fields = new java.util.LinkedHashMap<String, Object>();
        fields.putAll(Map.of("type", "result", "file", path, "nodeid", id,
                "line", line, "name", id, "duration", 0.1254, "outcome", status));
        fields.putAll(Map.of("message", message, "failures", failures, "output", output));
        fields.put("class", "TestExample");
        accept(fields);
    }

    private void end(int code) {
        end(code, Map.of());
    }

    private void end(int code, Map<String, Integer> counts) {
        accept(Map.of("type", "end", "exit", code, "counts", counts));
        reader.finish(code);
    }

    @Test public void projectAndFileCommandsKeepTheWorkingDirectoryAndArguments() {
        File root = files.getRoot();
        File helper = new File(root, "server/nb_pytest_runner.py");
        File test = new File(root, "tests/test with spaces.py");
        var one = PythonUnitTestRunner.pytestCommand(root, "python path", helper,
                new String[]{"-k", "a or b"}, test);
        assertEquals(List.of("python path", "-u", helper.getPath(), "-k", "a or b", test.getPath()), one.command());
        assertEquals(root, one.directory());
        assertTrue(one.redirectErrorStream());
        assertEquals(List.of("python path", "-u", helper.getPath()),
                PythonUnitTestRunner.pytestCommand(root, "python path", helper, new String[0], null).command());
    }

    @Test public void onlyExplicitPytestGetsAnEmptyUnsetArgumentFallback() {
        Properties props = new Properties();
        assertArrayEquals(new String[]{"*Test.py"}, (String[]) PythonTestManager.getTestRunParams(props)[1]);
        props.setProperty("nbproject.test.runner", "pytest");
        assertArrayEquals(new String[0], (String[]) PythonTestManager.getTestRunParams(props)[1]);
        assertEquals(1, props.size());
        props.setProperty("nbproject.test.params", "-k \"a or b\" -s");
        assertArrayEquals(new String[]{"-k", "a or b", "-s"}, (String[]) PythonTestManager.getTestRunParams(props)[1]);
    }

    @Test public void routesOnlyMatchingRecordsAndReportsMalformedWithoutDroppingOutput() {
        setup(1, false);
        int before = TestRuntime.RESULTS.outputText.size();
        assertNull(reader.convert("%PYTEST% {\"type\":\"end\",\"exit\":0}"));
        assertNull(reader.convert("%PYTEST-another% {\"type\":\"end\"}"));
        assertNotNull(reader.lineConvertor().convert("https://example.invalid/trace").get(0).getListener());
        for (String malformed : List.of("{", "{type:\"end\",exit:0,counts:{}}", "{\"type\":\"end\"}")) {
            String marked = MARKER + malformed;
            assertEquals(marked, reader.convert(marked).get(0).getText());
        }
        assertTrue(seen.contains("%PYTEST% {\"type\":\"end\",\"exit\":0}"));
        end(0);
        assertTrue(TestRuntime.RESULTS.outputText.subList(before, TestRuntime.RESULTS.outputText.size())
                .stream().anyMatch(s -> s.contains("3 marked record")));
        assertEquals(Status.ERROR, session.getAllTestCases().get(0).getStatus());
    }

    @Test public void unsupportedProtocolCannotTurnIntoSuccess() {
        setup(19, true);
        assertEquals(1, reader.convert(MARKER + "{\"type\":\"end\",\"exit\":0,\"counts\":{}}").size());
        reader.finish(0);
        assertTrue(session.getAllTestCases().get(0).getTrouble().getStackTrace()[0]
                .contains("nb_pytest_runner.py: unsupported pytest results protocol version 19"));
    }

    @Test public void firstFailureOrderedPhasesAndCapturedOutputShareOneResult() {
        setup(1, true);
        String id = "test with spaces.py::TestExample::test_x[alpha [beta]]";
        begin(A, id, 1);
        List<?> failures = List.of(
                Map.of("phase", "call", "message", "assert X", "frames",
                        List.of(Map.of("file", A, "line", 1, "function", "test_x"))),
                Map.of("phase", "teardown", "message", "teardown Y", "frames",
                        List.of(Map.of("file", A, "line", 3, "function", "cleanup"))));
        result(A, id, 1, "failed", "assert X", failures, "setup\ncall\nteardown");
        end(1, Map.of("failed", 1));
        assertEquals(1, session.getAllTestCases().size());
        Testcase test = session.getAllTestCases().get(0);
        assertEquals(id, test.getName());
        assertEquals(Status.FAILED, test.getStatus());
        assertEquals(A + "##1", test.getLocation());
        assertEquals(125, test.getTimeMillis());
        assertArrayEquals(new String[]{"--- call ---", "assert X", "test_x ("+A+"##1)",
            "--- teardown ---", "teardown Y", "cleanup ("+A+"##3)"}, test.getTrouble().getStackTrace());
        assertEquals(List.of("setup", "call", "teardown"), test.getOutput().stream().map(o -> o.getLine()).toList());
    }

    @Test public void fileSuitesFinishInSequenceEvenWhenAFileReturns() {
        setup(1, true);
        int before = TestRuntime.RESULTS.reportSizes.size();
        String[] paths = {A, A, B, A};
        for (int i = 0; i < paths.length; i++) {
            begin(paths[i], "case" + i, i + 1);
            result(paths[i], "case" + i, i + 1, "passed", "", List.of(), "");
        }
        end(0, Map.of("passed", 4));
        assertEquals(List.of(2, 1, 1), TestRuntime.RESULTS.reportSizes.subList(before,
                TestRuntime.RESULTS.reportSizes.size()));
        assertEquals(4, session.getAllTestCases().size());
    }

    @Test public void incompleteRunKeepsCompletedResultsAndAddsUnfinishedError() {
        setup(1, true);
        begin(A, "done", 1);
        result(A, "done", 1, "passed", "", List.of(), "");
        begin(B, "waiting", 2);
        reader.finish(130);
        var results = session.getAllTestCases();
        assertEquals(List.of(Status.PASSED, Status.ERROR, Status.ERROR),
                results.stream().map(Testcase::getStatus).toList());
        assertEquals("waiting", results.get(1).getName());
        assertEquals("Test did not finish.", results.get(1).getTrouble().getStackTrace()[0]);
        assertTrue(results.get(2).getTrouble().getStackTrace()[0].contains("130"));
    }

    @Test public void collectionAndNonstandardExitKeepPytestsExplanation() {
        setup(1, true);
        accept(Map.of("type", "collect_error", "file", A, "nodeid", "bad", "message", "SyntaxError",
                "location", Map.of("file", A, "line", 3)));
        reader.convert("Interrupted: 1 error during collection");
        end(2, Map.of("collect_error", 1));
        var tests = session.getAllTestCases();
        assertEquals(List.of(Status.ERROR, Status.ERROR), tests.stream().map(Testcase::getStatus).toList());
        assertEquals(A + "##3", tests.get(0).getLocation());
        assertTrue(tests.get(1).getTrouble().getStackTrace()[0].contains("1 error during collection"));
        for (int code : new int[]{3, 4, 6, 23}) {
            setup(1, true);
            reader.convert("synthetic explanation for " + code);
            end(code);
            assertEquals("pytest exit " + code, session.getAllTestCases().get(0).getName());
            assertEquals(Status.ERROR, session.getAllTestCases().get(0).getStatus());
        }
        setup(1, true);
        end(5);
        assertTrue(session.getAllTestCases().isEmpty());
    }

    @Test public void missingPairOrDifferentCountsCannotTurnAnIntactEndIntoSuccess() {
        for (var counts : List.of(Map.of("passed", 1, "failed", 1), Map.of("skipped", 1),
                Map.of("passed", 2), Map.of("passed", 1, "collect_error", 1))) {
            setup(1, true);
            begin(A, "received", 1);
            result(A, "received", 1, "passed", "", List.of(), "");
            end(1, counts);
            var tests = session.getAllTestCases();
            assertEquals(List.of(Status.PASSED, Status.ERROR), tests.stream().map(Testcase::getStatus).toList());
            assertEquals("received", tests.get(0).getName());
            assertTrue(tests.get(1).getTrouble().getStackTrace()[0].contains("do not match received counts"));
        }
        setup(1, true);
        begin(A, "received", 1);
        result(A, "received", 1, "passed", "", List.of(), "");
        end(0, Map.of("passed", 1, "skipped", 0));
        assertEquals(List.of(Status.PASSED), session.getAllTestCases().stream().map(Testcase::getStatus).toList());
    }

    @Test public void explicitExitRetainsFinishedPendingAndNamedErrorInOrder() {
        setup(1, true);
        begin(A, "finished", 1);
        result(A, "finished", 1, "passed", "", List.of(), "");
        begin(A, "pending", 3);
        reader.convert("Exit: stop here");
        int reports = TestRuntime.RESULTS.reportSizes.size();
        end(2, Map.of("passed", 1));
        var rows = session.getAllTestCases();
        assertEquals(List.of("finished", "pending", "pytest exit 2"), rows.stream().map(Testcase::getName).toList());
        assertEquals(A + "##3", rows.get(1).getLocation());
        assertTrue(rows.get(2).getTrouble().getStackTrace()[0].contains("stop here"));
        assertEquals(List.of(2, 1), TestRuntime.RESULTS.reportSizes.subList(reports,
                TestRuntime.RESULTS.reportSizes.size()));
    }

    @Test public void frameAndResultActionsUseOneBasedLinesIncludingLast() throws Exception {
        Path file = files.newFile("test with spaces (here).py").toPath();
        Files.writeString(file, "first\nmiddle\nlast");
        var fo = FileUtil.toFileObject(file.toFile());
        var shown = new AtomicInteger(-1);
        List<Line> lines = List.of(new PythonUnittestResultsTest.FixtureLine(0, shown),
                new PythonUnittestResultsTest.FixtureLine(1, shown), new PythonUnittestResultsTest.FixtureLine(2, shown));
        var set = new Line.Set() {
            @Override public List<? extends Line> getLines() { return lines; }
            @Override public Line getOriginal(int line) { return lines.get(line); }
            @Override public Line getCurrent(int line) { return lines.get(line); }
        };
        TestRuntime.COOKIES.put(fo, (LineCookie) () -> set);
        DataObject data = DataObject.find(fo);
        try {
            setup(1, true);
            var factory = new PythonTestNodeFactory();
            for (int n : new int[]{1, 3}) {
                String at = file + "##" + n;
                var test = new PythonTestCase("synthetic", "", session);
                test.setLocation(at);
                for (var node : List.of(factory.createTestMethodNode(test, PythonUnittestResultsTest.project()),
                        factory.createCallstackFrameNode("test (" + at + ")", null))) {
                    shown.set(-1);
                    node.getPreferredAction().actionPerformed(null);
                    SwingUtilities.invokeAndWait(() -> {});
                    assertEquals(n - 1, shown.get());
                }
            }
        } finally {
            data.setValid(false);
            TestRuntime.COOKIES.remove(fo);
        }
    }

    @Test public void missingPytestUsesTheExistingNoticeAndExactInterpreterOnlyOnClick() throws Exception {
        Path log = files.getRoot().toPath().resolve("pip args");
        Path python = files.newFile("invented python").toPath();
        Files.writeString(python, "#!/bin/sh\nprintf '%s\\n' \"$@\" > '" + log
                + "'\nprintf '%s\\n' 'error: externally-managed-environment' >&2\nexit 1\n");
        assertTrue(python.toFile().setExecutable(true));
        setup(1, true);
        reader = new PythonPytestResults(TOKEN, session, Manager.getInstance(),
                PythonUtility::noModuleInstalledHandler);
        reader.convert(python + ": No module named pytest");
        assertEquals("Install pytest", TestRuntime.NOTICES.detail);
        assertFalse(Files.exists(log));
        TestRuntime.NOTICES.action.actionPerformed(null);
        long deadline = System.nanoTime() + 10_000_000_000L;
        while ((!Files.exists(log) || Files.readAllLines(log).size() != 4) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(List.of("-m", "pip", "install", "pytest"), Files.readAllLines(log));
    }

    @Test public void systemManagedPipRefusalKeepsTheDiagnosticAndAddsOneVenvHint() throws Exception {
        var method = PythonUtility.class.getDeclaredMethod("pytestInstallOutput",
                java.util.concurrent.atomic.AtomicBoolean.class);
        method.setAccessible(true);
        var seen = new java.util.concurrent.atomic.AtomicBoolean();
        var stdout = (org.netbeans.api.extexecution.print.LineConvertor) method.invoke(null, seen);
        var stderr = (org.netbeans.api.extexecution.print.LineConvertor) method.invoke(null, seen);
        String diagnostic = "error: externally-managed-environment";
        var first = stderr.convert(diagnostic);
        assertEquals(diagnostic, first.get(0).getText());
        assertTrue(first.get(1).getText().contains(".venv"));
        assertEquals(1, stdout.convert(diagnostic).size());
    }
}
