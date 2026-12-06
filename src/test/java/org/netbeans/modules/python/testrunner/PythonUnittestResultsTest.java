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
