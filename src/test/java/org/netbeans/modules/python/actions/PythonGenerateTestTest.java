package org.netbeans.modules.python.actions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;
import static org.junit.Assert.*;

public class PythonGenerateTestTest {
    private Path interpreter(int result, Path output) throws Exception {
        Path executable = Files.createTempFile("pynguin-status-", ".sh");
        Files.writeString(executable, "#!/bin/sh\nprintf '%s\\n' \"$@\" > '" + output + "'\nexit " + result + "\n");
        assertTrue(executable.toFile().setExecutable(true, true));
        return executable;
    }

    @Test public void availableProbeUsesIsolatedImportDiscovery() throws Exception {
        Path output = Files.createTempFile("pynguin-probe-", ".txt");
        assertTrue(PythonGenerateTest.pynguinInstalled(interpreter(0, output).toString()));
        var arguments = Files.readAllLines(output);
        assertEquals(3, arguments.size());
        assertEquals("-I", arguments.get(0));
        assertEquals("-c", arguments.get(1));
        assertTrue(arguments.get(2).contains("importlib.util.find_spec('pynguin')"));
    }

    @Test public void missingModuleIsUnavailable() throws Exception {
        Path output = Files.createTempFile("pynguin-probe-", ".txt");
        assertFalse(PythonGenerateTest.pynguinInstalled(interpreter(1, output).toString()));
    }

    @Test public void failedProbeDoesNotClaimThatThePackageIsMissing() throws Exception {
        Path output = Files.createTempFile("pynguin-probe-", ".txt");
        try {
            PythonGenerateTest.pynguinInstalled(interpreter(2, output).toString());
            fail("failed interpreter must be reported separately");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("check failed"));
        }
    }
}
