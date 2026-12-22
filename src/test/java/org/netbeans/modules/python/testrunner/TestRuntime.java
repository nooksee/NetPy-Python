package org.netbeans.modules.python.testrunner;

import java.awt.event.ActionListener;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.openide.awt.Notification;
import org.openide.awt.NotificationDisplayer;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataLoader;
import org.openide.loaders.DataLoaderPool;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.UniFileLoader;
import org.netbeans.spi.extexecution.open.FileOpenHandler;
import org.openide.util.NbPreferences;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Synthetic services selected before the test JVM initializes the plugin. */
public class TestRuntime {
    static final Memory ROOT = new Memory(null, "");
    static final FixtureIOProvider IO = new FixtureIOProvider();
    static final Notices NOTICES = new Notices();
    static final Results RESULTS = new Results();
    static final Map<FileObject, LineCookie> COOKIES = new java.util.concurrent.ConcurrentHashMap<>();
    static FileObject openedFile;
    static int openedLine;

    public static class IsolatedServices implements TestRule {
        @Override public Statement apply(Statement statement, Description description) {
            return new Statement() {
                @Override public void evaluate() throws Throwable {
                    String[] keys = {"java.util.prefs.PreferencesFactory", "netbeans.user",
                        "netbeans.cachedir", "netbeans.python.lsp.dir"};
                    String[] previous = Arrays.stream(keys).map(System::getProperty).toArray(String[]::new);
                    Throwable[] failure = new Throwable[1];
                    try {
                        System.setProperty(keys[0], ForbiddenRoots.class.getName());
                        Path user = privateRoot().resolve("user");
                        System.setProperty(keys[1], user.toString());
                        System.setProperty(keys[2], user.resolve("var/cache").toString());
                        System.clearProperty(keys[3]);
                        Lookups.executeWith(new FixtureLookup(), () -> {
                            try { statement.evaluate(); } catch (Throwable ex) { failure[0] = ex; }
                        });
                        if (failure[0] != null) { throw failure[0]; }
                    } finally {
                        for (int i = 0; i < keys.length; i++) {
                            if (previous[i] == null) { System.clearProperty(keys[i]); }
                            else { System.setProperty(keys[i], previous[i]); }
                        }
                    }
                }
            };
        }

        static Path privateRoot() {
            // PythonUtility caches its user paths on first use, whichever test class runs first.
            return RuntimePaths.ROOT;
        }
    }

    private static class RuntimePaths {
        static final Path ROOT = createRoot();

        private static Path createRoot() {
            try {
                Path root = Files.createTempDirectory("netpy-test-runtime-");
                Files.createDirectory(root.resolve("user"));
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    try (var paths = Files.walk(root)) {
                        for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                            Files.delete(path);
                        }
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                }, "netpy-test-runtime-cleanup"));
                return root;
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }

    public static class FixtureLookup extends ProxyLookup {
        public FixtureLookup() {
            super(Lookups.fixed(new NbPreferences.Provider() {
                @Override public Preferences preferencesRoot() { return ROOT; }
                @Override public Preferences preferencesForModule(Class type) { return ROOT.node(type.getName().replace('.', '/')); }
            }, NOTICES, RESULTS, IO, new FixturePool(), (FileOpenHandler) (file, line) -> {
                openedFile = file;
                openedLine = line;
            }), Lookups.metaInfServices(TestRuntime.class.getClassLoader()));
        }
    }

    /** Keep execution input separate from the test JVM command channel. */
    static class FixtureIOProvider extends org.openide.windows.IOProvider {
        @Override public org.openide.windows.InputOutput getIO(String name, boolean newIO) {
            return org.openide.windows.InputOutput.NULL;
        }
        @Override public org.openide.windows.OutputWriter getStdOut() {
            return org.openide.windows.InputOutput.NULL.getOut();
        }
    }

    static class FixturePool extends DataLoaderPool {
        final UniFileLoader loader = new UniFileLoader(PythonUnittestResultsTest.FixtureData.class.getName()) {
            @Override protected void initialize() { super.initialize(); getExtensions().addExtension("py"); }
            @Override protected MultiDataObject createMultiObject(FileObject file) throws java.io.IOException {
                LineCookie lines = COOKIES.get(file);
                if (lines == null) { throw new java.io.IOException("synthetic line cookie absent"); }
                return new PythonUnittestResultsTest.FixtureData(file, this, lines);
            }
        };
        @Override protected java.util.Enumeration<? extends DataLoader> loaders() {
            return java.util.Collections.enumeration(java.util.List.of(loader));
        }
    }

    public static class ForbiddenRoots implements PreferencesFactory {
        @Override public Preferences userRoot() { throw new AssertionError("Preferences.userRoot forbidden"); }
        @Override public Preferences systemRoot() { throw new AssertionError("Preferences.systemRoot forbidden"); }
    }

    static class Results implements org.netbeans.modules.gsf.testrunner.ui.api.TestResultDisplayHandler.Spi<Object> {
        int outputs;
        int suites;
        int reports;
        @Override public Object create(org.netbeans.modules.gsf.testrunner.api.TestSession session) { return new Object(); }
        @Override public void displayOutput(Object token, String text, boolean error) { outputs++; }
        @Override public void displaySuiteRunning(Object token, String name) { suites++; }
        @Override public void displaySuiteRunning(Object token, org.netbeans.modules.gsf.testrunner.api.TestSuite suite) { suites++; }
        @Override public void displayReport(Object token, org.netbeans.modules.gsf.testrunner.api.Report report) { reports++; }
        @Override public void displayMessage(Object token, String text) { }
        @Override public void displayMessageSessionFinished(Object token, String text) { }
        @Override public int getTotalTests(Object token) { return 0; }
    }

    static class Memory extends AbstractPreferences {
        final Map<String, String> values = new HashMap<>();
        final Map<String, Memory> children = new HashMap<>();
        Memory(Memory parent, String name) { super(parent, name); }
        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { values.clear(); }
        @Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
        @Override protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }
        @Override protected AbstractPreferences childSpi(String name) { return children.computeIfAbsent(name, n -> new Memory(this, n)); }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }

    static class Notices extends NotificationDisplayer {
        String title;
        String detail;
        ActionListener action;
        int count;
        @Override public Notification notify(String title, Icon icon, String detail, ActionListener action, Priority priority) {
            this.title = title;
            this.detail = detail;
            this.action = action;
            count++;
            return new Notification() { @Override public void clear() { } };
        }
        @Override public Notification notify(String title, Icon icon, JComponent balloon, JComponent popup, Priority priority) {
            throw new AssertionError("unexpected notification overload");
        }
    }
}
