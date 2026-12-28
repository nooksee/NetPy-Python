package org.netbeans.modules.python;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The user's files stay in the user folder whatever server folder an install names; each missing file is
 * written once and an existing one is never touched.
 */
public class PythonFilesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void withoutAConfiguredFolderBothAreDotPythonlspInTheUserFolder() {
        Path user = Path.of("/u/.netpy/32");
        assertEquals(user.resolve(".pythonlsp"), PythonFiles.serverFolder(null, user.toString()));
        assertEquals(user.resolve(".pythonlsp"), PythonFiles.serverFolder("  ", user.toString()));
        assertEquals(user.resolve(".pythonlsp"), PythonFiles.userFolder(user.toString()));
    }

    @Test
    public void aConfiguredFolderMovesTheServerButNotTheUserFiles() {
        assertEquals(Path.of("/opt/netpy/netpy/pythonlsp"),
                PythonFiles.serverFolder("/opt/netpy/netpy/pythonlsp", "/u/.netpy/32"));
        assertEquals(Path.of("/u/.netpy/32/.pythonlsp"), PythonFiles.userFolder("/u/.netpy/32"));
    }

    @Test
    public void theUserFilesAreTheSettingsNotTheHelpers() {
        assertEquals(List.of("settings.json", "platforms.json", "envs.json"), PythonFiles.USER_FILES);
        assertEquals(List.of("schema.json", "nb_test_runner.py", "nb_pytest_runner.py", "toml_handler.py"),
                PythonFiles.SERVER_FILES);
    }

    @Test
    public void legacyRepositoryFileIsNeitherSeededNorChanged() throws IOException {
        Path folder = tmp.getRoot().toPath().resolve(".pythonlsp");
        Path repos = folder.resolve("repos.json");
        PythonFiles.Content content = name -> "{}";
        assertEquals(PythonFiles.USER_FILES, PythonFiles.writeUserFiles(folder, content));
        assertFalse(Files.exists(repos));
        byte[] saved = "[ { \"name\": \"legacy\" } ]\r\n".getBytes(StandardCharsets.UTF_8);
        Files.write(repos, saved);
        Files.delete(folder.resolve("platforms.json"));
        assertEquals(List.of("platforms.json"), PythonFiles.writeUserFiles(folder, content));
        assertArrayEquals(saved, Files.readAllBytes(repos));
    }

    @Test
    public void addsOnlyTheMissingPytestHelperToAnOlderServer() throws IOException {
        Path folder = tmp.newFolder("older-server").toPath();
        List<String> old = List.of("schema.json", "nb_test_runner.py", "toml_handler.py");
        for (String name : old) {
            Files.writeString(folder.resolve(name), "old " + name);
        }
        String helper = "nb_pytest_runner.py";
        assertEquals(List.of(helper), PythonFiles.writeMissing(folder, PythonFiles.SERVER_FILES,
                name -> "plugin " + name));
        assertEquals("plugin " + helper, Files.readString(folder.resolve(helper)));
        assertEquals(List.of(), PythonFiles.writeMissing(folder, PythonFiles.SERVER_FILES,
                name -> { throw new AssertionError(name); }));
        for (String name : old) {
            assertEquals("old " + name, Files.readString(folder.resolve(name)));
        }
    }

    @Test
    public void writesWhatIsMissingWithItsParentsAndKeepsWhatExists() throws IOException {
        Path folder = tmp.getRoot().toPath().resolve("a/b/.pythonlsp");
        List<String> first = PythonFiles.writeMissing(folder, PythonFiles.USER_FILES, name -> "plugin " + name);
        assertEquals(PythonFiles.USER_FILES, first);
        Files.writeString(folder.resolve("platforms.json"), "the user's own", StandardCharsets.UTF_8);
        Files.delete(folder.resolve("envs.json"));
        List<String> second = PythonFiles.writeMissing(folder, PythonFiles.USER_FILES, name -> "plugin " + name);
        assertEquals(List.of("envs.json"), second);
        assertEquals("the user's own", Files.readString(folder.resolve("platforms.json")));
        assertEquals("plugin settings.json", Files.readString(folder.resolve("settings.json")));
        assertTrue(Files.exists(folder.resolve("envs.json")));
    }

    @Test
    public void newStoreGetsOneRemovableDefaultAndAnOldStoreIsNotSeeded() throws IOException {
        Path folder = tmp.getRoot().toPath().resolve(".pythonlsp");
        Path envs = folder.resolve("envs.json");
        PythonFiles.Content defaults = name -> name.equals("envs.json") ? "{}" : "plugin " + name;
        assertEquals(PythonFiles.USER_FILES, PythonFiles.writeUserFiles(folder, defaults));
        assertEquals("{\"PYTHONUNBUFFERED\":\"1\"}", Files.readString(envs));
        for (String retained : List.of("{}", " { \"PYTHONUNBUFFERED\":\"0\", \"EMPTY\":\"\" }\n")) {
            Files.writeString(envs, retained);
            assertEquals(List.of(), PythonFiles.writeUserFiles(folder, defaults));
            assertEquals(retained, Files.readString(envs));
        }
        Files.delete(envs);
        assertEquals(List.of("envs.json"), PythonFiles.writeUserFiles(folder, defaults));
        assertEquals("{}", Files.readString(envs));
    }
}
