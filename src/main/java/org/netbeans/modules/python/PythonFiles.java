package org.netbeans.modules.python;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Where the plugin keeps its files, and the writing of each one that is missing.
 * <p>
 * Two folders. The server folder holds the language server's environment ({@code .venv}) and the helper
 * files that come with the plugin; it is the folder named by the system property
 * {@code netbeans.python.lsp.dir} when that is set (an install can carry a server it built once), and
 * {@code .pythonlsp} in the user folder otherwise. The user's own files (the server settings, the package
 * repositories, the Python platforms and environments, and the server's log) are always in {@code .pythonlsp}
 * in the user folder, so they survive a new install. When the property is not set, the two folders are the
 * same folder, as before.
 * <p>
 * This class uses nothing from NetBeans, so plain tests can load it.
 */
final class PythonFiles {

    /** The user's own files, kept in the user folder. */
    static final List<String> USER_FILES = List.of("settings.json", "repos.json", "platforms.json", "envs.json");

    /** The helper files that come with the plugin, kept beside the server. */
    static final List<String> SERVER_FILES = List.of("schema.json", "nb_test_runner.py",
            "nb_pytest_runner.py", "toml_handler.py");

    /** The server's log, kept in the user folder. */
    static final String LOG_FILE = "lsp_log_file";

    private PythonFiles() {
    }

    static Path userFolder(String userDir) {
        return Paths.get(userDir).resolve(".pythonlsp");
    }

    static Path serverFolder(String configured, String userDir) {
        return configured != null && !configured.isBlank() ? Paths.get(configured) : userFolder(userDir);
    }

    /** What the plugin supplies for one of its files. */
    @FunctionalInterface
    interface Content {

        String of(String name) throws IOException;
    }

    /** Seed unbuffered Run output only when the user store itself is new. */
    static List<String> writeUserFiles(Path folder, Content content) throws IOException {
        boolean fresh = Files.notExists(folder, LinkOption.NOFOLLOW_LINKS);
        return writeMissing(folder, USER_FILES, name -> fresh && "envs.json".equals(name)
                ? "{\"PYTHONUNBUFFERED\":\"1\"}" : content.of(name));
    }

    /**
     * Makes {@code folder} and its parents if needed, then writes each of {@code names} that the folder lacks,
     * from {@code content}. A file that exists is never written. Returns the names written.
     */
    static List<String> writeMissing(Path folder, List<String> names, Content content) throws IOException {
        Files.createDirectories(folder);
        List<String> written = new ArrayList<>();
        for (String name : names) {
            Path file = folder.resolve(name);
            if (!Files.exists(file)) {
                Files.writeString(file, content.of(name), StandardCharsets.UTF_8);
                written.add(name);
            }
        }
        return written;
    }
}
