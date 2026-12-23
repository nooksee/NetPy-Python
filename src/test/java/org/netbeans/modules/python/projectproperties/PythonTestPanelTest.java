package org.netbeans.modules.python.projectproperties;

import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import org.junit.Test;
import static org.junit.Assert.*;

public class PythonTestPanelTest {
    @Test public void pendingEditsDoNotCrossDialogLifetimes() throws Exception {
        var cancelled = new PythonCustomizerProvider.DialogEdits();
        Map<String, String> pending = Map.of("nbproject.test.runner", "pytest");
        cancelled.addPage(() -> pending);
        assertEquals(pending, cancelled.changes());

        var reopened = new PythonCustomizerProvider.DialogEdits();
        reopened.general(() -> false, () -> fail("Unedited General must not be saved"));
        reopened.addPage(Map::of); // Visited Build, but no edits.
        assertTrue(reopened.changes().isEmpty());
        assertFalse(reopened.save(null)); // No project access on this path.
        reopened.addPage(() -> Map.of("nbproject.test.runner", "unittest"));
        assertEquals(Map.of("nbproject.test.runner", "unittest"), reopened.changes());
        assertEquals(pending, cancelled.changes());
    }

    @Test public void emptyAndUnknownRunnerRenderWithoutChangingTheModel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var renderer = new PythonFrameworkCellRenderer();
            var list = new JList<String>();
            for (String value : new String[]{"", "unknown", null}) {
                var label = (JLabel) renderer.getListCellRendererComponent(list, value, -1, false, false);
                assertEquals(value == null ? "" : value, label.getText());
                assertNull(label.getIcon());
            }
        });
    }

    @Test public void runnerSwitchDoesNotStoreAnEffectivePatternOrTouchTheGenerator() {
        Map<String, String> before = Map.of("nbproject.test.runner", "unittest",
                "nbproject.test.params", "*Test.py", "nbproject.test.dir", "",
                "nbproject.test.generator.runner", "", "nbproject.test.generator.params", "--stored");
        Map<String, String> after = Map.of("nbproject.test.runner", "pytest",
                "nbproject.test.params", "", "nbproject.test.dir", "",
                "nbproject.test.generator.runner", "pynguin", "nbproject.test.generator.params", "");
        assertEquals(Map.of("nbproject.test.runner", "pytest"),
                PythonTestPanel.changes(before, after, false, false));
    }

    @Test public void explicitEditsDoNotRewriteTheOtherExistingValues() {
        Map<String, String> before = Map.of("nbproject.test.runner", "unittest",
                "nbproject.test.params", "-p *Spec.py", "nbproject.test.generator.dir", "old");
        Map<String, String> after = Map.of("nbproject.test.runner", "unittest",
                "nbproject.test.params", "", "nbproject.test.generator.dir", "new");
        assertEquals(Map.of("nbproject.test.params", "", "nbproject.test.generator.dir", "new"),
                PythonTestPanel.changes(before, after, true, true));
        assertTrue(PythonTestPanel.changes(before, before, false, true).isEmpty());
    }

    @Test public void explicitlyChoosingTheOldEffectiveValueStillSavesItInBothDirections() {
        for (String start : new String[]{"pytest", "unittest"}) {
            String previous = "pytest".equals(start) ? "" : "*Test.py";
            String next = "pytest".equals(start) ? "unittest" : "pytest";
            Map<String, String> before = Map.of("nbproject.test.runner", start, "nbproject.test.params", previous);
            Map<String, String> after = Map.of("nbproject.test.runner", next, "nbproject.test.params", previous);
            assertEquals(after, PythonTestPanel.changes(before, after, true, false));
            assertEquals(Map.of("nbproject.test.runner", next),
                    PythonTestPanel.changes(before, after, false, false));
        }
    }
}
