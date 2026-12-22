package org.netbeans.modules.python.options;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runners.model.Statement;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.util.lookup.Lookups;
import static org.junit.Assert.*;

public class PythonPlatformPanelTest {
    @Rule public final TestRule syntheticServices = (statement, description) -> new Statement() {
        @Override public void evaluate() throws Throwable {
            String key = "java.util.prefs.PreferencesFactory";
            String previous = System.getProperty(key);
            Throwable[] failure = {null};
            try {
                System.setProperty(key, TestRuntime.ForbiddenRoots.class.getName());
                Lookups.executeWith(new TestRuntime.FixtureLookup(), () -> {
                    try { statement.evaluate(); } catch (Throwable ex) { failure[0] = ex; }
                });
                if (failure[0] != null) { throw failure[0]; }
            } finally {
                if (previous == null) { System.clearProperty(key); } else { System.setProperty(key, previous); }
            }
        }
    };

    static Component field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (Component) f.get(object);
    }
    static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container) { layout((Container) child); }
        }
    }
    static int buttons(Container root, String text) {
        int count = 0;
        for (Component child : root.getComponents()) {
            if (child instanceof JButton && ((JButton) child).getText().equals(text)) { count++; }
            if (child instanceof Container) { count += buttons((Container) child, text); }
        }
        return count;
    }
    @Test public void actionsAreBelowTheListAndDetailsAsInJava() throws Exception {
        Throwable[] failure = {null};
        SwingUtilities.invokeAndWait(() -> {
            PythonPlatformPanel panel = new PythonPlatformPanel(new PythonPlatformOptionsPanelController());
            try {
                panel.setSize(1000, 640);
                layout(panel);
                JButton add = (JButton) field(panel, "newPlatform");
                JButton remove = (JButton) field(panel, "removePlatform");
                Component details = field(panel, "infoTabbedPane");
                Component list = field(panel, "platformScrollPane");
                assertEquals("Add Interpreter...", add.getText());
                assertEquals(add.getY(), remove.getY());
                assertTrue(add.getY() >= details.getY() + details.getHeight());
                assertTrue(add.getY() >= list.getY() + list.getHeight());
                assertEquals(0, buttons(panel, "Auto Detect"));
                assertEquals(1, buttons(panel, "Make Default"));
                assertFalse(remove.isEnabled() && panel.isLoaded());
            } catch (Throwable ex) { failure[0] = ex; }
            finally { panel.RP.shutdown(); }
        });
        if (failure[0] != null) { throw new AssertionError(failure[0]); }
    }
    @Test public void autoDetectBelongsToTheAddChooserWithoutAParentFolderField() throws Exception {
        Throwable[] failure = {null};
        SwingUtilities.invokeAndWait(() -> {
            PythonPlatformPanel panel = new PythonPlatformPanel(new PythonPlatformOptionsPanelController());
            try {
                JFileChooser chooser = panel.addPlatformChooser();
                assertEquals("Add Python Interpreter", chooser.getDialogTitle());
                assertEquals(JFileChooser.FILES_ONLY, chooser.getFileSelectionMode());
                assertEquals(1, buttons(chooser.getAccessory(), "Auto Detect"));
                assertFalse(((javax.swing.JTextField) field(panel, "command")).isEditable());
                JTabbedPane tabs = (JTabbedPane) field(panel, "infoTabbedPane");
                assertEquals(3, tabs.getTabCount());
                assertEquals("Main", tabs.getTitleAt(0));
            } catch (Throwable ex) { failure[0] = ex; }
            finally { panel.RP.shutdown(); }
        });
        if (failure[0] != null) { throw new AssertionError(failure[0]); }
    }

    @Test public void blankDraftAndEmptyValueAreValidButMissingAndDuplicateNamesAreNot() throws Exception {
        Throwable[] failure = {null};
        SwingUtilities.invokeAndWait(() -> {
            PythonPlatformPanel panel = new PythonPlatformPanel(new PythonPlatformOptionsPanelController());
            try {
                Field loaded = PythonPlatformPanel.class.getDeclaredField("loaded");
                loaded.setAccessible(true);
                loaded.setBoolean(panel, true);
                Component help = field(panel, "emptyVariables");
                JTable table = (JTable) field(panel, "userEnvsTable");
                DefaultTableModel rows = (DefaultTableModel) table.getModel();
                assertTrue(help.isVisible());
                rows.addRow(new Object[]{"", ""});
                assertFalse(help.isVisible());
                assertTrue(panel.valid());
                rows.addRow(new Object[]{"EMPTY", ""});
                assertTrue(panel.valid());
                table.moveColumn(0, 1);
                assertTrue(panel.valid());
                rows.setValueAt("orphan value", 0, 1);
                assertFalse(panel.valid());
                rows.setValueAt(" EMPTY ", 0, 0);
                assertFalse(panel.valid());
                rows.setRowCount(0);
                assertTrue(help.isVisible());
            } catch (Throwable ex) { failure[0] = ex; }
            finally { panel.RP.shutdown(); }
        });
        if (failure[0] != null) { throw new AssertionError(failure[0]); }
    }
}
