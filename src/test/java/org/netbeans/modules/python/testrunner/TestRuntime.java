package org.netbeans.modules.python.testrunner;

import java.awt.event.ActionListener;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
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
    static final Notices NOTICES = new Notices();
    static final Map<FileObject, LineCookie> COOKIES = new java.util.concurrent.ConcurrentHashMap<>();
    static FileObject openedFile;
    static int openedLine;

    public static class FixtureLookup extends ProxyLookup {
        public FixtureLookup() {
            super(Lookups.fixed(new NbPreferences.Provider() {
                @Override public Preferences preferencesRoot() { return ROOT; }
                @Override public Preferences preferencesForModule(Class type) { return ROOT.node(type.getName().replace('.', '/')); }
            }, NOTICES, new FixturePool(), (FileOpenHandler) (file, line) -> {
                openedFile = file;
                openedLine = line;
            }), Lookups.metaInfServices(TestRuntime.class.getClassLoader()));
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
