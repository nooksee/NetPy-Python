package org.netbeans.modules.python.options;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.javatuples.Quartet;
import org.json.JSONArray;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The built-in index is a front door, not a saved repository or a credential. */
public class PythonPackageRepositoryPanelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final class Passwords implements PythonPackageRepositoryPanel.RepositoryPasswords {
        final Map<String, char[]> values = new HashMap<>();
        final List<String> reads = new ArrayList<>();
        final List<String> saves = new ArrayList<>();

        @Override
        public char[] read(String login) {
            assertFalse("The built-in index has no credential", login.isEmpty());
            reads.add(login);
            char[] value = values.get(login);
            return value == null ? null : value.clone();
        }

        @Override
        public void save(String login, char[] password) {
            assertFalse("The built-in index has no credential", login.isEmpty());
            saves.add(login);
            values.put(login, password.clone());
        }
    }

    private final Passwords passwords = new Passwords();

    private PythonPackageRepositoryPanel panel(Path file, PythonPackageRepositoryOptionsPanelController controller) {
        PythonPackageRepositoryPanel panel = new PythonPackageRepositoryPanel(controller, file.toFile(), passwords, () -> { });
        panel.load();
        return panel;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(PythonPackageRepositoryPanel panel, String name) throws Exception {
        Field field = PythonPackageRepositoryPanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(panel);
    }

    private static void action(PythonPackageRepositoryPanel panel, String name) throws Exception {
        Method method = PythonPackageRepositoryPanel.class.getDeclaredMethod(name + "ButtonActionPerformed", java.awt.event.ActionEvent.class);
        method.setAccessible(true);
        method.invoke(panel, new Object[]{null});
    }

    private static void entry(PythonPackageRepositoryPanel panel, String name, String url, String login, String password) throws Exception {
        PythonPackageRepositoryPanelTest.<JTextField>field(panel, "nameTextField").setText(name);
        PythonPackageRepositoryPanelTest.<JTextField>field(panel, "urlTextField").setText(url);
        PythonPackageRepositoryPanelTest.<JTextField>field(panel, "loginTextField").setText(login);
        PythonPackageRepositoryPanelTest.<JPasswordField>field(panel, "passPasswordField").setText(password);
    }

    private static JList<Quartet<String, String, String, String>> list(PythonPackageRepositoryPanel panel) throws Exception {
        return field(panel, "repoList");
    }

    private static boolean hasHelp(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JLabel && ((JLabel) child).getText().contains("Extra or private")) {
                return true;
            }
            if (child instanceof Container && hasHelp((Container) child)) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    private interface Trial {
        void run() throws Exception;
    }

    private static void onScreen(Trial trial) throws Exception {
        Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                trial.run();
            } catch (Throwable ex) {
                failure[0] = ex;
            }
        });
        // Drain the injected refresh, without starting the real package manager.
        SwingUtilities.invokeAndWait(() -> { });
        if (failure[0] != null) {
            throw new AssertionError(failure[0]);
        }
    }

    @Test
    public void aFreshPageShowsPyPIFirstAndExplainsTheExtraIndexes() throws Exception {
        onScreen(() -> {
            var controller = new PythonPackageRepositoryOptionsPanelController();
            var panel = panel(tmp.getRoot().toPath().resolve("repos.json"), controller);
            assertEquals(1, list(panel).getModel().getSize());
            assertEquals("PyPI (built-in, always used)", list(panel).getModel().getElementAt(0).getValue0());
            assertEquals("https://pypi.org/simple", list(panel).getModel().getElementAt(0).getValue1());
            assertTrue(hasHelp(panel));
            assertFalse(controller.isChanged());
            assertFalse(PythonPackageRepositoryPanelTest.<JButton>field(panel, "updateButton").isEnabled());
            assertFalse(PythonPackageRepositoryPanelTest.<JButton>field(panel, "removeButton").isEnabled());
            assertTrue(passwords.reads.isEmpty());
            assertTrue(passwords.saves.isEmpty());
        });
    }

    @Test
    public void openingAndClosingDoesNotCreateAnAbsentFile() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("repos.json");
        onScreen(() -> {
            var panel = panel(file, new PythonPackageRepositoryOptionsPanelController());
            panel.store();
            assertFalse(Files.exists(file));
            assertTrue(passwords.reads.isEmpty());
            assertTrue(passwords.saves.isEmpty());
        });
    }

    @Test
    public void openingAndClosingKeepsExistingBytesAndMakesNoCredentialSave() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("repos.json");
        byte[] before = "[\r\n  {\"name\":\"Invented\", \"url\":\"https://packages.invalid/simple\", \"login\":\"tester\"}\r\n]\r\n"
                .getBytes(StandardCharsets.UTF_8);
        Files.write(file, before);
        passwords.values.put("tester", "invented".toCharArray());
        onScreen(() -> {
            var controller = new PythonPackageRepositoryOptionsPanelController();
            var panel = panel(file, controller);
            assertEquals(2, list(panel).getModel().getSize());
            assertEquals("Invented", list(panel).getModel().getElementAt(1).getValue0());
            panel.store();
            assertArrayEquals(before, Files.readAllBytes(file));
            assertEquals(List.of("tester"), passwords.reads);
            assertTrue(passwords.saves.isEmpty());
            assertFalse(controller.isChanged());
        });
    }

    @Test
    public void directActionsCannotEditOrRemoveTheBuiltInRow() throws Exception {
        onScreen(() -> {
            var controller = new PythonPackageRepositoryOptionsPanelController();
            var panel = panel(tmp.getRoot().toPath().resolve("repos.json"), controller);
            var builtin = list(panel).getModel().getElementAt(0);
            entry(panel, "replacement", "https://replacement.invalid", "test", "invented");
            action(panel, "update");
            action(panel, "remove");
            assertEquals(1, list(panel).getModel().getSize());
            assertEquals(builtin, list(panel).getModel().getElementAt(0));
            assertFalse(controller.isChanged());
            panel.store();
            assertTrue(passwords.reads.isEmpty());
            assertTrue(passwords.saves.isEmpty());
        });
    }

    @Test
    public void anExtraIndexRoundTripsWithoutSavingPyPIOrItsCredential() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("repos.json");
        onScreen(() -> {
            var panel = panel(file, new PythonPackageRepositoryOptionsPanelController());
            entry(panel, "Invented", "https://packages.invalid/simple", "tester", "invented");
            action(panel, "add");
            panel.store();
            JSONArray saved = new JSONArray(Files.readString(file));
            assertEquals(1, saved.length());
            assertEquals("Invented", saved.getJSONObject(0).getString("name"));
            assertEquals("https://packages.invalid/simple", saved.getJSONObject(0).getString("url"));
            assertEquals("tester", saved.getJSONObject(0).getString("login"));
            assertFalse(saved.getJSONObject(0).has("pass"));
            assertFalse(Files.readString(file).contains("pypi.org"));
            var reloaded = panel(file, new PythonPackageRepositoryOptionsPanelController());
            assertEquals(2, list(reloaded).getModel().getSize());
            assertEquals("invented", list(reloaded).getModel().getElementAt(1).getValue3());
            assertEquals(List.of("tester"), passwords.saves);
            assertEquals(List.of("tester"), passwords.reads);
        });
    }

    @Test
    public void anExtraIndexCanStillBeUpdatedAndRemoved() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("repos.json");
        onScreen(() -> {
            var panel = panel(file, new PythonPackageRepositoryOptionsPanelController());
            entry(panel, "Invented", "https://packages.invalid/simple", "tester", "invented");
            action(panel, "add");
            list(panel).setSelectedIndex(1);
            assertTrue(PythonPackageRepositoryPanelTest.<JButton>field(panel, "updateButton").isEnabled());
            assertTrue(PythonPackageRepositoryPanelTest.<JButton>field(panel, "removeButton").isEnabled());
            entry(panel, "Updated", "https://updated.invalid/simple", "tester", "changed");
            action(panel, "update");
            panel.store();
            assertEquals("Updated", new JSONArray(Files.readString(file)).getJSONObject(0).getString("name"));
            assertArrayEquals("changed".toCharArray(), passwords.values.get("tester"));
            action(panel, "remove");
            panel.store();
            assertEquals(0, new JSONArray(Files.readString(file)).length());
            assertEquals(1, list(panel).getModel().getSize());
        });
    }

    @Test
    public void repeatedLoadsDoNotDuplicatePyPIOrMarkThePageChanged() throws Exception {
        onScreen(() -> {
            var controller = new PythonPackageRepositoryOptionsPanelController();
            var panel = panel(tmp.getRoot().toPath().resolve("repos.json"), controller);
            panel.load();
            panel.load();
            assertEquals(1, list(panel).getModel().getSize());
            list(panel).clearSelection();
            assertFalse(PythonPackageRepositoryPanelTest.<JButton>field(panel, "updateButton").isEnabled());
            assertFalse(PythonPackageRepositoryPanelTest.<JButton>field(panel, "removeButton").isEnabled());
            assertFalse(controller.isChanged());
            assertTrue(passwords.reads.isEmpty());
        });
    }
}
