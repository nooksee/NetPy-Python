package org.netbeans.modules.python.testrunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TestRule;
import org.junit.runners.model.Statement;
import org.netbeans.api.project.Project;
import org.netbeans.modules.gsf.testrunner.api.Status;
import org.netbeans.modules.gsf.testrunner.api.TestSession;
import org.netbeans.modules.gsf.testrunner.api.TestSuite;
import org.netbeans.modules.gsf.testrunner.api.Testcase;
import org.netbeans.modules.python.PythonUtility;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.MultiFileLoader;
import org.openide.text.Line;
import org.openide.util.Lookup;
import org.openide.util.NbPreferences;
import org.openide.util.lookup.Lookups;
import static org.junit.Assert.*;

public class PythonUnittestResultsTest {
    @Rule public final TestRule syntheticServices = (statement, description) -> new Statement() {
        @Override public void evaluate() throws Throwable {
            String property = "java.util.prefs.PreferencesFactory";
            String previous = System.getProperty(property);
            System.setProperty(property, TestRuntime.ForbiddenRoots.class.getName());
            Throwable[] failure = new Throwable[1];
            try {
                Lookups.executeWith(new TestRuntime.FixtureLookup(), () -> {
                    try { statement.evaluate(); } catch (Throwable ex) { failure[0] = ex; }
                });
                if (failure[0] != null) { throw failure[0]; }
            } finally {
                if (previous == null) { System.clearProperty(property); }
                else { System.setProperty(property, previous); }
            }
        }
    };

    static Project project() {
        return new Project() {
            final FileObject folder = FileUtil.createMemoryFileSystem().getRoot();
            @Override public FileObject getProjectDirectory() { return folder; }
            @Override public Lookup getLookup() { return Lookup.EMPTY; }
        };
    }

    static PythonUnitTestRunner.PythonTestOutputLine parser() {
        assertSame(TestRuntime.ROOT, NbPreferences.root());
        TestSession session = new TestSession("synthetic unittest", project(), TestSession.SessionType.TEST);
        var parser = new PythonUnitTestRunner.PythonTestOutputLine(null, session);
        parser.testSuite = new TestSuite("invented");
        session.addSuite(parser.testSuite);
        return parser;
    }

    @Test public void fractionalSecondsAreMilliseconds() {
        var parser = parser();
        parser.LINE_CONVERTOR.convert("%TEST_FINISHED% time=0.125 test_first (invented.Tests) test_path=/invented/test.py##1");
        parser.LINE_CONVERTOR.convert("%TEST_FINISHED% time=1.9 test_last (invented.Tests) test_path=/invented/test.py##3");
        parser.LINE_CONVERTOR.convert("%TEST_FINISHED% time=0.0006 test_round (invented.Tests) test_path=/invented/test.py##3");
        List<Testcase> cases = parser.testSession.getAllTestCases();
        assertEquals(125, cases.get(0).getTimeMillis());
        assertEquals(1900, cases.get(1).getTimeMillis());
        assertEquals(1, cases.get(2).getTimeMillis());
    }

    @Test public void secondFormatKeepsNameMessageAndLocation() {
        var parser = parser();
        parser.LINE_CONVERTOR.convert("%TEST_SKIPPED% time=0.125 testname=test_second reason=synthetic reason test_path=/invented/test.py##3");
        Testcase result = parser.testSession.getAllTestCases().get(0);
        assertEquals("test_second", result.getName());
        assertEquals("test_second", result.getDisplayName());
        assertEquals("synthetic reason ", result.getOutput().get(0).getLine());
        assertEquals("/invented/test.py##3", result.getLocation());
        assertEquals(Status.SKIPPED, result.getStatus());
    }

    @Test public void ordinaryLinesReachTheExistingLinkersAndMissingModuleHandler() {
        var parser = parser();
        assertNull(parser.LINE_CONVERTOR.convert("plain output"));
        assertNull(parser.LINE_CONVERTOR.convert("https://example.invalid/test"));
        var linked = parser.newLineConvertor().convert("https://example.invalid/test");
        assertNotNull(linked.get(0).getListener());
        int before = TestRuntime.NOTICES.count;
        parser.newLineConvertor().convert("/invented/python: No module named ordinary");
        assertEquals(before + 1, TestRuntime.NOTICES.count);
        assertNotNull(TestRuntime.NOTICES.action);
    }

    @Test public void pipMissingHasNoInstallButOrdinaryMissingStillDoes() throws Exception {
        // A process stand-in emits Python's exact missing-module line; no install action is invoked.
        Process process = new ProcessBuilder("/usr/bin/printf", "%s\n", "/invented/python: No module named pip").start();
        String line = new String(process.getInputStream().readAllBytes()).strip();
        assertEquals(0, process.waitFor());
        PythonUtility.noModuleInstalledHandler(line);
        assertTrue(TestRuntime.NOTICES.title.contains("pip"));
        assertTrue(TestRuntime.NOTICES.title.contains("/invented/python"));
        assertTrue(TestRuntime.NOTICES.detail.contains(".venv"));
        assertNull(TestRuntime.NOTICES.action);
        PythonUtility.noModuleInstalledHandler("/invented/python: No module named ordinary");
        assertNotNull(TestRuntime.NOTICES.action);
        assertTrue(TestRuntime.NOTICES.detail.contains("Install"));
    }

    @Test public void exactPipBoundaryAndFakeInstallerKeepTheWholeOrdinaryName() throws Exception {
        assertSame("execution IO must be synthetic", TestRuntime.IO, org.openide.windows.IOProvider.getDefault());
        Path folder = Files.createTempDirectory("netpy-module-boundary-");
        Path command = folder.resolve("python");
        Path arguments = folder.resolve("arguments");
        Files.writeString(command, "#!/bin/sh\n/usr/bin/printf '%s\\n' \"$@\" > '" + arguments + "'\n");
        command.toFile().setExecutable(true);
        try {
            PythonUtility.noModuleInstalledHandler(command + ": No module named pip");
            assertNull(TestRuntime.NOTICES.action);
            assertTrue(TestRuntime.NOTICES.detail.contains(".venv"));
            assertFalse(Files.exists(arguments));
            for (String name : new String[]{"pip3", "pip_tools", "pip.tools", "pip-tools", "ordinary2", "Module_Name", "pip\u03b1"}) {
                PythonUtility.noModuleInstalledHandler(command + ": No module named " + name);
                assertNotNull("ordinary module " + name, TestRuntime.NOTICES.action);
                assertEquals("Install " + name, TestRuntime.NOTICES.detail);
                TestRuntime.NOTICES.action.actionPerformed(null);
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                while ((!Files.exists(arguments) || !Files.readString(arguments).endsWith(name + "\n"))
                        && System.nanoTime() < deadline) { Thread.sleep(20); }
                assertEquals(List.of("-m", "pip", "install", name), Files.readAllLines(arguments));
            }
            int before = TestRuntime.NOTICES.count;
            PythonUtility.noModuleInstalledHandler(command + ": No module named pip@invalid");
            PythonUtility.noModuleInstalledHandler("ModuleNotFoundError: No module named 'ordinary'");
            assertEquals("never classify a partial or quoted token as pip", before, TestRuntime.NOTICES.count);
        } finally {
            Files.deleteIfExists(arguments);
            Files.deleteIfExists(command);
            Files.delete(folder);
        }
    }

    @Test public void prefixLikeOutputReachesExistingLinkersExactlyOnce() throws Exception {
        var parser = parser();
        Path file = Files.createTempFile("netpy-prefix-link-", ".py");
        var original = PythonUtility.FILE_CONVERTOR;
        AtomicInteger calls = new AtomicInteger();
        PythonUtility.FILE_CONVERTOR = line -> { calls.incrementAndGet(); return original.convert(line); };
        try {
            for (String prefix : new String[]{"%TEST_custom", "%SUITE_custom", "%TEST_FINISHED%garbage", "%SUITE_SUCCESS%garbage"}) {
                String web = prefix + " https://example.invalid/test";
                assertNull(parser.LINE_CONVERTOR.convert(web));
                int before = calls.get();
                var linked = parser.newLineConvertor().convert(web);
                assertEquals(before + 1, calls.get());
                assertNotNull(linked);
                assertEquals(1, linked.size());
                assertNotNull(linked.get(0).getListener());
                String frame = prefix + "  File \"" + file + "\", line 1, in test";
                assertNull(parser.LINE_CONVERTOR.convert(frame));
                before = calls.get();
                parser.newLineConvertor().convert(frame);
                assertEquals(before + 1, calls.get());
            }
            var frame = parser.newLineConvertor().convert("  File \"" + file + "\", line 1, in test");
            assertNotNull(frame.get(0).getListener());
            frame.get(0).getListener().outputLineAction(null);
            assertEquals(1, TestRuntime.openedLine);
        } finally { PythonUtility.FILE_CONVERTOR = original; Files.delete(file); }
    }

    @Test public void knownSuiteStartPrefixStillLinksAnOrdinaryUrl() {
        assertOrdinaryStartLineLinks("%SUITE_STARTING% https://example.invalid/help");
    }

    @Test public void knownTestStartPrefixStillLinksAnOrdinaryUrl() {
        assertOrdinaryStartLineLinks("%TEST_STARTED% https://example.invalid/help");
    }

    private void assertOrdinaryStartLineLinks(String line) {
        TestSession session = new TestSession("synthetic ordinary start", project(), TestSession.SessionType.TEST);
        var parser = new PythonUnitTestRunner.PythonTestOutputLine(
                org.netbeans.modules.gsf.testrunner.ui.api.Manager.getInstance(), session);
        var original = PythonUtility.FILE_CONVERTOR;
        AtomicInteger calls = new AtomicInteger();
        PythonUtility.FILE_CONVERTOR = text -> { calls.incrementAndGet(); return original.convert(text); };
        try {
            var linked = parser.newLineConvertor().convert(line);
            assertNotNull(line, linked);
            assertEquals(1, linked.size());
            assertEquals(line, linked.get(0).getText());
            assertNotNull("ordinary URL must reach the HTTP linker: " + line, linked.get(0).getListener());
            assertEquals("ordinary line reaches the file linker once", 1, calls.get());
            assertNull("ordinary output cannot start a suite", parser.testSuite);
            assertNull(parser.LINE_CONVERTOR.convert(line));
        } finally { PythonUtility.FILE_CONVERTOR = original; }
    }

    @Test public void measuredUnittestAndDoctestStartsKeepTheirForms() {
        var manager = org.netbeans.modules.gsf.testrunner.ui.api.Manager.getInstance();
        for (String name : new String[]{"Invented", "Bêta,Alpha", "invented.Tests,_Private.Δelta"}) {
            TestSession session = new TestSession("synthetic suite names", project(), TestSession.SessionType.TEST);
            var parser = new PythonUnitTestRunner.PythonTestOutputLine(manager, session);
            String line = "%SUITE_STARTING% " + name;
            var output = parser.newLineConvertor().convert(line);
            assertEquals(line, output.get(0).getText());
            assertNull(output.get(0).getListener());
            assertEquals(name, parser.testSuite.getName());
            for (String description : new String[]{"test_one (test_unittest.Alpha.test_one)",
                    "test_two (test_unittest.Bêta.test_two)", "example (test_doctest)", "test_doctest.example (1)"}) {
                String start = "%TEST_STARTED% " + description;
                output = parser.newLineConvertor().convert(start);
                assertEquals(start, output.get(0).getText());
                assertNull(output.get(0).getListener());
            }
            assertTrue(session.getAllTestCases().isEmpty());
            assertNotNull(parser.LINE_CONVERTOR.convert("%SUITE_SUCCESS%"));
            assertNotNull(parser.LINE_CONVERTOR.convert("%SUITE_FINISHED% time=0.0000"));
        }
    }

    @Test public void actualEmptyHelperRunStartsAndFinishesAnEmptySuite() throws Exception {
        Path folder = Files.createTempDirectory("netpy-empty-helper-");
        Path file = folder.resolve("test_empty.py");
        Files.writeString(file, "# synthetic empty test module\n");
        try {
            Path runner = Path.of("src/main/resources/org/netbeans/modules/python/nb_test_runner.py").toAbsolutePath();
            Process process = new ProcessBuilder("/usr/bin/python3", "-I", "-B", runner.toString(), "-f", file.toString())
                    .redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes());
            assertEquals(output, 0, process.waitFor());
            assertTrue(output, output.startsWith("%SUITE_STARTING% \n"));
            var manager = org.netbeans.modules.gsf.testrunner.ui.api.Manager.getInstance();
            TestSession session = new TestSession("synthetic empty helper", project(), TestSession.SessionType.TEST);
            var parser = new PythonUnitTestRunner.PythonTestOutputLine(manager, session);
            int reports = TestRuntime.RESULTS.reports;
            for (String line : output.split("\\R")) {
                var converted = parser.newLineConvertor().convert(line);
                assertNotNull("empty helper record: " + line, converted);
                assertEquals(1, converted.size());
                assertEquals(line, converted.get(0).getText());
                assertNull(converted.get(0).getListener());
            }
            assertEquals("", parser.testSuite.getName());
            assertTrue(session.getAllTestCases().isEmpty());
            assertEquals(reports + 1, TestRuntime.RESULTS.reports);
        } finally { Files.delete(file); Files.delete(folder); }
    }

    @Test public void helperRecordsKeepAllStatusesBothFormatsAndSuiteOutput() throws Exception {
        TestSession session = new TestSession("synthetic record forms", project(), TestSession.SessionType.TEST);
        var manager = org.netbeans.modules.gsf.testrunner.ui.api.Manager.getInstance();
        var parser = new PythonUnitTestRunner.PythonTestOutputLine(manager, session);
        var original = PythonUtility.FILE_CONVERTOR;
        AtomicInteger linkerCalls = new AtomicInteger();
        PythonUtility.FILE_CONVERTOR = line -> { linkerCalls.incrementAndGet(); return original.convert(line); };
        try {
            List<String> records = new ArrayList<>();
            records.add("%SUITE_STARTING% invented.Tests");
            records.add("%TEST_STARTED% test_first (invented.Tests)");
            for (String marker : new String[]{"FINISHED", "FAILED", "ERROR", "SKIPPED"}) {
                records.add("%TEST_" + marker + "% time=0.125 test_first (invented.Tests) message=synthetic test_path=/invented/test.py##1");
                records.add("%TEST_" + marker + "% time=1.9 testname=test_second message=synthetic test_path=/invented/test.py##3");
            }
            records.add("%SUITE_FAILURES% 2");
            records.add("%SUITE_ERRORS% 2");
            records.add("%SUITE_SUCCESS%");
            int outputs = TestRuntime.RESULTS.outputs;
            for (String record : records) {
                var output = parser.newLineConvertor().convert(record);
                assertNotNull(record, output);
                assertEquals(1, output.size());
                assertEquals(record, output.get(0).getText());
                assertNull(output.get(0).getListener());
            }
            assertEquals("runner records do not double-convert", 0, linkerCalls.get());
            List<Testcase> cases = session.getAllTestCases();
            assertEquals(8, cases.size());
            Status[] statuses = {Status.PASSED, Status.FAILED, Status.ERROR, Status.SKIPPED};
            for (int i = 0; i < cases.size(); i++) {
                assertEquals(statuses[i / 2], cases.get(i).getStatus());
                assertEquals(i % 2 == 0 ? 125 : 1900, cases.get(i).getTimeMillis());
                assertEquals(i % 2 == 0 ? "/invented/test.py##1" : "/invented/test.py##3", cases.get(i).getLocation());
            }
            assertEquals(outputs + 4, TestRuntime.RESULTS.outputs);
            // Finish a separate passing suite, so the real Manager never promotes an IDE window.
            TestSession passing = new TestSession("synthetic passing suite", project(), TestSession.SessionType.TEST);
            var suiteParser = new PythonUnitTestRunner.PythonTestOutputLine(manager, passing);
            int reports = TestRuntime.RESULTS.reports;
            suiteParser.LINE_CONVERTOR.convert("%SUITE_STARTING% invented.Passing");
            suiteParser.LINE_CONVERTOR.convert("%TEST_FINISHED% time=0.125 test_pass (invented.Passing) test_path=/invented/test.py##1");
            assertNotNull(suiteParser.newLineConvertor().convert("%SUITE_FINISHED% time=0.1250"));
            assertEquals(reports + 1, TestRuntime.RESULTS.reports);
        } finally {
            PythonUtility.FILE_CONVERTOR = original;
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    @Test public void resultAndTracebackJumpsUseFirstAndLastLines() throws Exception {
        Path file = Files.createTempFile("netpy-unittest-lines-", ".py");
        Files.writeString(file, "first\nmiddle\nlast");
        FileObject fo = FileUtil.toFileObject(file.toFile());
        AtomicInteger shown = new AtomicInteger(-1);
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < 3; i++) { lines.add(new FixtureLine(i, shown)); }
        Line.Set set = new Line.Set() {
            @Override public List<? extends Line> getLines() { return lines; }
            @Override public Line getOriginal(int line) { return lines.get(line); }
            @Override public Line getCurrent(int line) { return lines.get(line); }
        };
        TestRuntime.COOKIES.put(fo, (LineCookie) () -> set);
        DataObject data = DataObject.find(fo);
        assertTrue(data instanceof FixtureData);
        try {
            var parser = parser();
            parser.LINE_CONVERTOR.convert("%TEST_FINISHED% time=0.125 test_first (invented.Tests) test_path=" + file + "##1");
            Testcase result = parser.testSession.getAllTestCases().get(0);
            var factory = new PythonTestNodeFactory();
            for (int number : new int[]{1, 3, 0, 99}) {
                result.setLocation(file + "##" + number);
                shown.set(-1);
                factory.createTestMethodNode(result, project()).getPreferredAction().actionPerformed(null);
                SwingUtilities.invokeAndWait(() -> { });
                assertEquals("result jump for " + number, Math.max(0, Math.min(2, number - 1)), shown.get());
            }
            for (int number : new int[]{1, 3}) {
                TestRuntime.openedFile = null;
                TestRuntime.openedLine = -1;
                var converted = parser.newLineConvertor().convert("  File \"" + file + "\", line " + number + ", in test");
                assertNotNull(converted.get(0).getListener());
                converted.get(0).getListener().outputLineAction(null);
                assertEquals(fo, TestRuntime.openedFile);
                // NetBeans FileOpenHandler takes a one-based line; its IDE implementation opens it.
                assertEquals("traceback jump for " + number, number, TestRuntime.openedLine);
            }
        } finally {
            data.setValid(false);
            TestRuntime.COOKIES.remove(fo);
            Files.delete(file);
        }
    }

    @Test public void theExistingPythonHelperProducesTheTestMethodsFirstLine() throws Exception {
        Path folder = Files.createTempDirectory("netpy-unittest-helper-");
        Path file = folder.resolve("test_invented.py");
        Files.writeString(file, "import unittest\nclass Invented(unittest.TestCase):\n    def test_pass(self):\n        self.assertTrue(True)\n");
        Path runner = Path.of("src/main/resources/org/netbeans/modules/python/nb_test_runner.py").toAbsolutePath();
        Process process = new ProcessBuilder("/usr/bin/python3", "-I", "-B", runner.toString(), "-f", file.toString())
                .redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(output, 0, process.waitFor());
        var parser = parser();
        for (String line : output.split("\\R")) {
            if (line.startsWith("%TEST_FINISHED%")) { parser.LINE_CONVERTOR.convert(line); }
        }
        assertEquals(output, 1, parser.testSession.getAllTestCases().size());
        Testcase result = parser.testSession.getAllTestCases().get(0);
        assertEquals(file + "##3", result.getLocation());
        assertEquals(Status.PASSED, result.getStatus());
        FileObject fo = FileUtil.toFileObject(file.toFile());
        AtomicInteger shown = new AtomicInteger(-1);
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < 4; i++) { lines.add(new FixtureLine(i, shown)); }
        Line.Set set = new Line.Set() {
            @Override public List<? extends Line> getLines() { return lines; }
            @Override public Line getOriginal(int line) { return lines.get(line); }
            @Override public Line getCurrent(int line) { return lines.get(line); }
        };
        TestRuntime.COOKIES.put(fo, (LineCookie) () -> set);
        DataObject data = DataObject.find(fo);
        try {
            new PythonTestNodeFactory().createTestMethodNode(result, project()).getPreferredAction().actionPerformed(null);
            SwingUtilities.invokeAndWait(() -> { });
            assertEquals("helper result opens the def statement, not its body", 2, shown.get());
        } finally {
            data.setValid(false);
            TestRuntime.COOKIES.remove(fo);
        }
        Files.delete(file);
        Files.delete(folder);
    }

    static class FixtureData extends MultiDataObject {
        final Lookup lookup;
        FixtureData(FileObject file, MultiFileLoader loader, LineCookie lines) throws IOException {
            super(file, loader);
            lookup = Lookups.singleton(lines);
        }
        @Override public Lookup getLookup() { return lookup; }
    }

    static class FixtureLine extends Line {
        final int number;
        final AtomicInteger shown;
        FixtureLine(int number, AtomicInteger shown) { super(Lookup.EMPTY); this.number = number; this.shown = shown; }
        @Override public int getLineNumber() { return number; }
        @Override public void show(int kind, int column) { shown.set(number); }
        @Override public void setBreakpoint(boolean value) { }
        @Override public boolean isBreakpoint() { return false; }
        @Override public void markError() { }
        @Override public void unmarkError() { }
        @Override public void markCurrentLine() { }
        @Override public void unmarkCurrentLine() { }
    }
}
