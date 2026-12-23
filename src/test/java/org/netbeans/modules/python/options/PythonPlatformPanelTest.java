package org.netbeans.modules.python.options;

import java.awt.Component;
import java.awt.Container;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JSplitPane;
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

    @Test public void openingBoundsRespectInsetsNegativeOriginAndOwner() {
        Rectangle usable = PythonPlatformDialog.usableBounds(new Rectangle(-1440, 80, 1440, 900),
                new Insets(28, 14, 44, 10));
        assertEquals(new Rectangle(-1426, 108, 1416, 828), usable);
        assertEquals(new Rectangle(-1030, 210, 760, 700), PythonPlatformDialog.openingBounds(usable,
                new Rectangle(-1150, 180, 1000, 760)));
        assertEquals(new Rectangle(-770, 108, 760, 700), PythonPlatformDialog.openingBounds(usable,
                new Rectangle(-120, 90, 300, 120)));
        assertEquals(new Rectangle(-1098, 172, 760, 700), PythonPlatformDialog.openingBounds(usable, null));
    }

    @Test public void openingBoundsFitBelowThePreviousMinimum() {
        Rectangle usable = PythonPlatformDialog.usableBounds(new Rectangle(250, -90, 680, 510),
                new Insets(24, 8, 20, 12));
        assertEquals(new Rectangle(258, -66, 660, 466), usable);
        assertEquals(usable, PythonPlatformDialog.openingBounds(usable, new Rectangle(500, 120, 900, 700)));
    }

    @Test public void foldingSystemVariablesDoesNotChangeInclusionOrEitherTable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var controller = new PythonPlatformOptionsPanelController();
            var panel = new PythonPlatformPanel(controller);
            try {
                var split = (JSplitPane) field(panel, "envsSplitPane");
                var toggle = (JToggleButton) field(panel, "showSystemVariables");
                var system = (JTable) field(panel, "sysEnvsTable");
                var user = (JTable) field(panel, "userEnvsTable");
                var include = (JCheckBox) field(panel, "sysCheckBox");
                ((DefaultTableModel) system.getModel()).addRow(new Object[]{"SYSTEM_FIXTURE", "unchanged"});
                ((DefaultTableModel) user.getModel()).addRow(new Object[]{"USER_FIXTURE", "editable"});
                controller.loaded();
                assertNull(split.getBottomComponent());
                assertEquals("Show System Variables", toggle.getText());
                assertEquals(KeyEvent.VK_S, toggle.getMnemonic());
                for (boolean selected : new boolean[]{false, true}) {
                    include.setSelected(selected);
                    toggle.doClick();
                    assertSame(field(panel, "sysEnvsPanel"), split.getBottomComponent());
                    assertEquals("Hide System Variables", toggle.getText());
                    assertFalse(system.isCellEditable(0, 1));
                    assertEquals("unchanged", system.getValueAt(0, 1));
                    assertEquals("editable", user.getValueAt(0, 1));
                    assertTrue(user.isCellEditable(0, 1));
                    assertEquals(selected, include.isSelected());
                    toggle.doClick();
                    assertNull(split.getBottomComponent());
                    assertEquals(0, split.getDividerSize());
                    assertEquals(selected, include.isSelected());
                    assertFalse(controller.isChanged());
                }
            } catch (Exception ex) {
                throw new AssertionError(ex);
            } finally {
                panel.RP.shutdown();
            }
        });
    }
}
