package org.netbeans.modules.python;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** New user folders use Ruff; writing missing files never migrates a saved profile. */
public class RuffDefaultsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String resource(String name) throws IOException {
        try (InputStream in = RuffDefaultsTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void ruffFormatsAtTheExistingLineLength() throws IOException {
        JsonNode plugins = new ObjectMapper().readTree(resource("settings.json")).path("plugins");
        assertTrue(plugins.path("ruff").path("enabled").asBoolean());
        assertTrue(plugins.path("ruff").path("formatEnabled").asBoolean());
        assertEquals(80, plugins.path("ruff").path("lineLength").asInt());
        for (String name : List.of("black", "pyflakes", "pycodestyle", "autopep8", "yapf")) {
            assertFalse(name, plugins.path(name).path("enabled").asBoolean());
        }
        assertTrue(plugins.path("isort").path("enabled").asBoolean());
        assertTrue(plugins.path("mccabe").path("enabled").asBoolean());
    }

    @Test
    public void theSchemaAcceptsTheShippedProfileAndRejectsMistypedRuffValues() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
                .getSchema(resource("schema.json"));
        JsonNode profile = mapper.readTree(resource("settings.json"));
        assertTrue(schema.validate(profile).toString(), schema.validate(profile).isEmpty());
        for (String bad : List.of("{\"enabled\":\"yes\"}", "{\"formatEnabled\":1}",
                "{\"lineLength\":0}", "{\"lineLength\":80.5}")) {
            JsonNode changed = mapper.readTree(resource("settings.json"));
            ((com.fasterxml.jackson.databind.node.ObjectNode) changed.path("plugins"))
                    .set("ruff", mapper.readTree(bad));
            assertFalse(bad, schema.validate(changed).isEmpty());
        }
    }

    @Test
    public void writingMissingFilesKeepsAnOldBlackProfileByteForByte() throws IOException {
        Path user = tmp.newFolder().toPath();
        byte[] saved = "{\r\n  \"plugins\": {\"black\": {\"enabled\": true}}\r\n}\r\n"
                .getBytes(StandardCharsets.UTF_8);
        Files.write(user.resolve("settings.json"), saved);
        assertTrue(PythonFiles.writeMissing(user, List.of("settings.json"), RuffDefaultsTest::resource).isEmpty());
        assertArrayEquals(saved, Files.readAllBytes(user.resolve("settings.json")));
    }

    @Test
    public void aFreshFolderGetsTheRuffProfileOnce() throws IOException {
        Path user = tmp.newFolder().toPath();
        assertEquals(List.of("settings.json"),
                PythonFiles.writeMissing(user, List.of("settings.json"), RuffDefaultsTest::resource));
        assertEquals(resource("settings.json"), Files.readString(user.resolve("settings.json")));
        assertTrue(PythonFiles.writeMissing(user, List.of("settings.json"), RuffDefaultsTest::resource).isEmpty());
    }

    @Test
    public void installAndTheConfigsPageBothListRuff() throws IOException {
        // Do not initialize PythonUtility: its terminal preferences belong to the running IDE.
        String source = Files.readString(Path.of("src/main/java/org/netbeans/modules/python/PythonUtility.java"));
        String dependencies = source.split("public static String\\[\\] LSP_DEPS = new String\\[\\]\\{", 2)[1]
                .split("};", 2)[0];
        assertTrue(dependencies.contains("\"python-lsp-ruff\""));
        String panel = Files.readString(Path.of(
                "src/main/java/org/netbeans/modules/python/options/PythonLspServerConfigsPanel.java"));
        String packages = panel.split("public static String\\[\\] PACKAGES = \\{", 2)[1].split("};", 2)[0];
        assertTrue(packages.contains("\"python-lsp-ruff\""));
    }
}
