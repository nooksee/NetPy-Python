package org.netbeans.modules.python;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Is every package the language server needs installed in its environment? An install that stopped half way
 * leaves the server answering its version while other packages are missing; this check sees that, so the
 * plugin repairs the install instead of keeping it.
 * <p>
 * This class uses nothing from NetBeans, so plain tests can load it.
 */
final class ServerPackages {

    /** The start of CHECK's answer line; any other output (a warning, an error) is not an answer. */
    static final String ANSWER = "missing:";

    /** Prints ANSWER and the names, among its arguments, of the distributions that are not installed. */
    static final String CHECK = "import importlib.metadata as m, sys\n"
            + "missing = []\n"
            + "for n in sys.argv[1:]:\n"
            + "    try: m.version(n)\n"
            + "    except m.PackageNotFoundError: missing.append(n)\n"
            + "print('missing:' + ' '.join(missing))\n";

    private ServerPackages() {
    }

    /** The distribution names of pip requirement specifiers: {@code python-lsp-server[all]} gives python-lsp-server. */
    static List<String> names(String... specs) {
        List<String> out = new ArrayList<>();
        for (String s : specs) {
            String n = s.split("[\\[<>=!~;\\s]", 2)[0].strip();
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    /** The command that runs CHECK isolated (-I: no user site, no environment variables, no working folder on the path). */
    static String[] command(String python, String... specs) {
        List<String> cmd = new ArrayList<>(Arrays.asList(python, "-I", "-c", CHECK));
        cmd.addAll(names(specs));
        return cmd.toArray(String[]::new);
    }

    /**
     * The missing names in CHECK's output; empty when all are installed. Output with no answer line (the check
     * could not run) gives the one name "?", so the server counts as not installed.
     */
    static List<String> missing(String output) {
        String answer = null;
        for (String line : (output == null ? "" : output).split("\\R")) {
            if (line.startsWith(ANSWER)) {
                answer = line.substring(ANSWER.length()).strip();
            }
        }
        if (answer == null) {
            return List.of("?");
        }
        return answer.isEmpty() ? List.of() : Arrays.asList(answer.split("\\s+"));
    }
}
