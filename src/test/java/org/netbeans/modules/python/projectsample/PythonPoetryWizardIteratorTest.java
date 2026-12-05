package org.netbeans.modules.python.projectsample;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Invented interpreters exercise selection and creation, never a real Python installation. */
public class PythonPoetryWizardIteratorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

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
        assertTrue(source.contains("PythonUtility.getPoetryPythonPath(python, owner.getProjectDirectory())"));
        assertTrue(source.contains(".getFileObject(\"nbproject/project.properties\")"));
    }
}
