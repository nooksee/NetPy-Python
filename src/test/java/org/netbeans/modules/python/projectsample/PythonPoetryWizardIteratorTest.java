package org.netbeans.modules.python.projectsample;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.TestRule;
import org.netbeans.api.project.Project;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Invented interpreters exercise selection and creation, never a real Python installation. */
public class PythonPoetryWizardIteratorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    @Rule public final TestRule syntheticServices = new TestRuntime.IsolatedServices();

    private Path interpreter(String name, boolean available) throws IOException {
        Path interpreter = tmp.getRoot().toPath().resolve(name);
        Path trace = tmp.getRoot().toPath().resolve(name + ".trace");
        String quotedTrace = "'" + trace.toString().replace("'", "'\\''") + "'";
        Files.writeString(interpreter, "#!/bin/sh\n"
                + "printf '%s\\n' \"$*\" >> " + quotedTrace + "\n"
                + "if [ \"$1\" = '-I' ] && [ \"$2\" = '-m' ] && [ \"$3\" = 'poetry' ] && [ \"$4\" = '--version' ]; then\n"
                + "  exit " + (available ? "0" : "1") + "\nfi\n"
                + "if [ \"$1\" = '-m' ] && [ \"$2\" = 'poetry' ] && [ \"$3\" = 'new' ]; then\n"
                + "  mkdir -p \"$4\"\n  printf '%s\\n' 'invented project' > \"$4/pyproject.toml\"\n  exit 0\nfi\nexit 73\n");
        assertTrue(interpreter.toFile().setExecutable(true));
        return interpreter;
    }

    private static void create(ProcessBuilder command) throws Exception {
        Process process = command.redirectErrorStream(true).start();
        assertTrue(process.waitFor(5, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue());
    }

    @Test
    public void chosenPythonWithPoetryKeepsTheExistingNewCommand() throws Exception {
        Path chosen = interpreter("chosen", true);
        Path server = interpreter("server", true);
        List<String> messages = new ArrayList<>();
        ProcessBuilder command = PythonPoetryWizardIterator.poetryProject(chosen.toString(), server.toString(),
                "invented", tmp.getRoot(), messages::add);
        assertNotNull(command);
        assertEquals(List.of(chosen.toString(), "-m", "poetry", "new", "invented", "--name", "invented"), command.command());
        create(command);
        assertTrue(Files.exists(tmp.getRoot().toPath().resolve("invented/pyproject.toml")));
        assertEquals(List.of("-I -m poetry --version", "-m poetry new invented --name invented"),
                Files.readAllLines(tmp.getRoot().toPath().resolve("chosen.trace")));
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("server.trace")));
        assertTrue(messages.isEmpty());
    }

    @Test
    public void theServerCreatesTheProjectWhenOnlyItHasPoetry() throws Exception {
        Path chosen = interpreter("chosen", false);
        Path server = interpreter("server", true);
        List<String> messages = new ArrayList<>();
        ProcessBuilder command = PythonPoetryWizardIterator.poetryProject(chosen.toString(), server.toString(),
                "invented", tmp.getRoot(), messages::add);
        assertNotNull(command);
        assertEquals(server.toString(), command.command().get(0));
        create(command);
        assertEquals(List.of("-I -m poetry --version"), Files.readAllLines(tmp.getRoot().toPath().resolve("chosen.trace")));
        assertEquals(List.of("-I -m poetry --version", "-m poetry new invented --name invented"),
                Files.readAllLines(tmp.getRoot().toPath().resolve("server.trace")));
        assertTrue(Files.exists(tmp.getRoot().toPath().resolve("invented/pyproject.toml")));
        assertTrue(messages.isEmpty());
    }

    @Test
    public void neitherPythonWithPoetryShowsTheNextActionAndCreatesNothing() throws Exception {
        Path chosen = interpreter("chosen", false);
        Path server = interpreter("server", false);
        List<String> messages = new ArrayList<>();
        assertNull(PythonPoetryWizardIterator.poetryProject(chosen.toString(), server.toString(),
                "invented", tmp.getRoot(), messages::add));
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("invented")));
        assertEquals(1, messages.size());
        assertTrue(messages.get(0).contains("Install Poetry"));
        assertTrue(messages.get(0).contains("repair the language server"));
        assertEquals(List.of("-I -m poetry --version"), Files.readAllLines(tmp.getRoot().toPath().resolve("chosen.trace")));
        assertEquals(List.of("-I -m poetry --version"), Files.readAllLines(tmp.getRoot().toPath().resolve("server.trace")));
    }

    @Test
    public void anUnreadableOrMissingChosenExecutableCanUseTheServer() throws Exception {
        Path server = interpreter("server", true);
        ProcessBuilder command = PythonPoetryWizardIterator.poetryProject(
                tmp.getRoot().toPath().resolve("missing").toString(), server.toString(),
                "invented", tmp.getRoot(), message -> { throw new AssertionError(message); });
        assertNotNull(command);
        assertEquals(server.toString(), command.command().get(0));
    }

    @Test
    public void theChosenProjectInterpreterAndWorkOrderOnePathsStayUnchanged() throws IOException {
        // The synthetic command trial does not boot the full IDE's project owner and template services.
        String source = Files.readString(Path.of(
                "src/main/java/org/netbeans/modules/python/projectsample/PythonPoetryWizardIterator.java"));
        assertTrue(source.contains("final String python = (String) wiz.getProperty(\"python\");"));
        assertTrue(source.contains("saveProjectInterpreter(owner, python);"));
        assertTrue(source.contains("getPoetryPythonPath(python, project)"));
    }

    @Test
    public void interpreterWriterKeepsTheProjectVenvRelativeAndTheFallbackAbsolute() throws Exception {
        Path root = tmp.newFolder("project with spaces").toPath();
        Path settings = Files.createDirectory(root.resolve("nbproject")).resolve("project.properties");
        String untouched = "# keep\r\nnbproject.test.runner : pytest\r\n";
        Files.writeString(settings, untouched);
        Path chosen = tmp.newFile("chosen-python").toPath();
        Files.writeString(chosen, "#!/bin/sh\nprintf '%s\\n' \"$PWD/.venv (Activated)\"\n");
        assertTrue(chosen.toFile().setExecutable(true));
        FileUtil.refreshFor(root.toFile());
        FileObject folder = FileUtil.toFileObject(root.toFile());
        assertNotNull(folder);
        Project owner = new Project() {
            @Override public FileObject getProjectDirectory() { return folder; }
            @Override public Lookup getLookup() { return Lookup.EMPTY; }
        };
        PythonPoetryWizardIterator.saveProjectInterpreter(owner, chosen.toString());
        Properties saved = new Properties();
        try (var in = Files.newInputStream(settings)) { saved.load(in); }
        String expected = org.openide.util.Utilities.isWindows() ? ".venv/Scripts/python.exe" : ".venv/bin/python";
        assertEquals(expected, saved.getProperty("nbproject.python_path"));
        Files.writeString(chosen, "#!/bin/sh\nexit 0\n");
        PythonPoetryWizardIterator.saveProjectInterpreter(owner, chosen.toString());
        try (var in = Files.newInputStream(settings)) { saved.load(in); }
        assertEquals(chosen.toString(), saved.getProperty("nbproject.python_path"));
        assertTrue(Files.readString(settings).contains(untouched));
    }
}
