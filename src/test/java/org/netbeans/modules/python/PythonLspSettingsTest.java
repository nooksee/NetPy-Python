package org.netbeans.modules.python;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

/** Legacy compatibility exists only in the outgoing configuration. */
public class PythonLspSettingsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @SuppressWarnings("unchecked")
    private Map<String, Object> settings(String input) {
        return (Map<String, Object>) PythonLspSettings.payload(input).get("pylsp");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> plugins(Map<String, Object> settings) {
        return (Map<String, Object>) settings.get("plugins");
    }

    @SuppressWarnings("unchecked")
    private Object enabled(Map<String, Object> plugins, String name) {
        return ((Map<String, Object>) plugins.get(name)).get("enabled");
    }

    @Test public void thePartialLegacyProfileKeepsItsPreRuffDefaults() {
        Map<String, Object> plugins = plugins(settings("{}"));
        assertEquals(false, enabled(plugins, "ruff"));
        for (String name : List.of("pyflakes", "pycodestyle", "mccabe")) {
            assertEquals(true, enabled(plugins, name));
        }
    }

    @Test public void explicitLegacyPluginChoicesAndOtherValuesStayAsTheyAre() {
        Map<String, Object> values = settings("{\"configurationSources\":[\"pycodestyle\"],\"auto_pop_completion\":true,"
                + "\"plugins\":{\"black\":{\"enabled\":true,\"line_length\":80},"
                + "\"pyflakes\":{\"enabled\":false},\"pycodestyle\":{\"maxLineLength\":99},\"mccabe\":{\"enabled\":false}}}");
        Map<String, Object> plugins = plugins(values);
        assertEquals(false, enabled(plugins, "ruff"));
        assertEquals(false, enabled(plugins, "pyflakes"));
        assertEquals(true, enabled(plugins, "pycodestyle"));
        assertEquals(false, enabled(plugins, "mccabe"));
        assertEquals(true, enabled(plugins, "black"));
        assertTrue(new Gson().toJson(values).contains("maxLineLength"));
        assertEquals(List.of("pycodestyle"), values.get("configurationSources"));
        assertFalse(values.containsKey("auto_pop_completion"));
    }

    @Test public void anExplicitRuffChoiceIsNotOverridden() {
        for (boolean enabled : List.of(true, false)) {
            String input = "{\"plugins\":{\"ruff\":{\"enabled\":" + enabled + "}}}";
            assertEquals(input, new Gson().toJson(settings(input)));
        }
    }

    @Test public void aConfiguredRuffObjectWithoutAnEnabledFlagIsAlsoAnExplicitChoice() {
        String input = "{\"plugins\":{\"ruff\":{\"lineLength\":90}}}";
        assertEquals(input, new Gson().toJson(settings(input)));
    }

    @Test public void repeatedPayloadsDoNotRewriteTheSavedProfile() throws Exception {
        Path saved = tmp.newFile().toPath();
        byte[] before = "{\r\n\"plugins\":{\"black\":{\"enabled\":true}}\r\n}\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(saved, before);
        Map<String, Object> first = PythonLspSettings.payload(Files.readString(saved));
        assertEquals(first, PythonLspSettings.payload(Files.readString(saved)));
        assertArrayEquals(before, Files.readAllBytes(saved));
        assertFalse(Files.readString(saved).contains("ruff"));
    }

    @Test public void bothSendersUseTheSamePayloadAndTheSaveWritesOnlyInput() throws Exception {
        String opened = Files.readString(Path.of("src/main/java/org/netbeans/modules/python/project/PythonProjectOpenedHook.java"));
        String panel = Files.readString(Path.of("src/main/java/org/netbeans/modules/python/options/PythonLspServerConfigsPanel.java"));
        assertTrue(opened.contains("PythonLspSettings.payload("));
        assertTrue(panel.contains("PythonLspSettings.payload(jsonSettings)"));
        assertTrue(panel.contains("Files.writeString(PythonUtility.SETTINGS.toPath(),\n                        jsonSettings)"));
    }

    @Test public void malformedPluginObjectsAreNotReplacedWithInventedSettings() {
        for (String input : List.of("{\"plugins\":null}", "{\"plugins\":{\"pyflakes\":false}}")) {
            try { PythonLspSettings.payload(input); fail(input); }
            catch (JsonParseException expected) { }
        }
        assertNull(PythonLspSettings.payload("null"));
    }
}
