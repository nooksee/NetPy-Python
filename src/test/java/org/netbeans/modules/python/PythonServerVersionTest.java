package org.netbeans.modules.python;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The language server counts as installed whatever name argparse gives it in its version line.
 */
public class PythonServerVersionTest {

    @Test
    public void acceptsTheLineOfPython313AndOlder() {
        assertTrue(ServerVersionLine.names("__main__.py v1.12.0"));
    }

    @Test
    public void acceptsTheLineOfPython314() {
        assertTrue(ServerVersionLine.names("python -m pylsp v1.15.0"));
        assertTrue(ServerVersionLine.names("python3.14 -m pylsp v1.15.0\n"));
        assertTrue(ServerVersionLine.names("/home/u/.venv/bin/python -m pylsp v1.15.0"));
    }

    @Test
    public void acceptsTheLineOfPython314OnWindowsAndFreeThreaded() {
        assertTrue(ServerVersionLine.names("python.exe -m pylsp v1.15.0"));
        assertTrue(ServerVersionLine.names("pythonw.exe -m pylsp v1.15.0"));
        assertTrue(ServerVersionLine.names("python3.14t -m pylsp v1.15.0"));
    }

    @Test
    public void acceptsTheLineOfTheConsoleScript() {
        assertTrue(ServerVersionLine.names("pylsp v1.15.0"));
    }

    @Test
    public void refusesAMissingServer() {
        assertFalse(ServerVersionLine.names("/home/u/.venv/bin/python: No module named pylsp"));
        assertFalse(ServerVersionLine.names(""));
        assertFalse(ServerVersionLine.names(null));
        assertFalse(ServerVersionLine.names("UNKNOW"));
    }

    @Test
    public void refusesATraceback() {
        assertFalse(ServerVersionLine.names("Traceback (most recent call last):\n  File \"x\", line 1\nImportError: pylsp v1"));
    }
}
