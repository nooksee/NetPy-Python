package org.netbeans.modules.python;

import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A server install that stopped half way counts as not installed, so the plugin repairs it; a check that could
 * not run counts the same way.
 */
public class ServerPackagesTest {

    @Test
    public void namesDropExtrasAndVersions() {
        assertEquals(List.of("python-lsp-server", "black", "isort", "pytest"),
                ServerPackages.names("python-lsp-server[all]", "black>=24", "isort ; python_version>'3'", "pytest"));
    }

    @Test
    public void theCheckRunsIsolatedAndKeepsTheExtras() {
        assertArrayEquals(new String[]{"/v/bin/python", "-I", "-c", ServerPackages.CHECK, "python-lsp-server[all]", "pdoc"},
                ServerPackages.command("/v/bin/python", "python-lsp-server[all]", "pdoc>=14"));
    }

    @Test
    public void theCheckIsOnePythonProgramThatAnswersOnOneLine() {
        assertTrue(ServerPackages.CHECK.startsWith("import importlib.metadata as m, re, sys\n"));
        assertTrue(ServerPackages.CHECK.contains("print('missing:' + ' '.join(missing))\n"));
        assertTrue(ServerPackages.CHECK.contains("q.marker.evaluate({'extra': e})"));
    }

    @Test
    public void allInstalledIsAnEmptyAnswer() {
        assertTrue(ServerPackages.missing("missing:\n").isEmpty());
        assertTrue(ServerPackages.missing("some warning on stderr\nmissing:").isEmpty());
    }

    @Test
    public void aHalfFinishedInstallNamesWhatIsMissing() {
        assertEquals(List.of("pdoc", "poetry"), ServerPackages.missing("missing:pdoc poetry\n"));
    }

    @Test
    public void aServerWithoutRuffNeedsRepair() {
        assertEquals(List.of("python-lsp-ruff"), ServerPackages.missing("missing:python-lsp-ruff\n"));
        assertArrayEquals(new String[]{"/v/bin/python", "-I", "-c", ServerPackages.CHECK, "python-lsp-ruff"},
                ServerPackages.command("/v/bin/python", "python-lsp-ruff"));
    }

    @Test
    public void noAnswerMeansNotInstalled() {
        assertEquals(List.of("?"), ServerPackages.missing("Traceback (most recent call last):\n  ...\n"));
        assertEquals(List.of("?"), ServerPackages.missing(""));
        assertEquals(List.of("?"), ServerPackages.missing(null));
    }
}
