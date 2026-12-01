package org.netbeans.modules.python;

/**
 * Reads the output of {@code python -m pylsp --version}. Python 3.13 and older print
 * {@code "__main__.py v1.x"}; Python 3.14 prints {@code "python -m pylsp v1.x"}, because argparse now
 * names a module run with -m by its module. Kept free of NetBeans classes so that a plain test can load it.
 */
public final class ServerVersionLine {

    private ServerVersionLine() {
    }

    /** Whether the output names an installed server. */
    public static boolean names(String commandOutput) {
        return commandOutput != null
                && commandOutput.strip().matches("(?s)(__main__\\.py|\\S*pythonw?[0-9.]*t?(\\.exe)? -m pylsp|pylsp) v\\d.*");
    }
}
