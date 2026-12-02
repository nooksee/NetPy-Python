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

    /**
     * Prints ANSWER and the names of the distributions that are not installed, among its arguments. An argument
     * NAME[EXTRA] also checks every requirement NAME declares for that extra and this platform (python-lsp-server[all]
     * brings pylint, pyflakes and others as siblings, which an install stopped half way can lack). Markers are
     * evaluated with packaging when the environment has it; without it, any requirement naming the extra counts.
     */
    static final String CHECK = "import importlib.metadata as m, re, sys\n"
            + "try:\n"
            + "    from packaging.requirements import Requirement\n"
            + "except Exception:\n"
            + "    Requirement = None\n"
            + "missing = []\n"
            + "def has(n):\n"
            + "    try:\n"
            + "        m.version(n)\n"
            + "        return True\n"
            + "    except m.PackageNotFoundError:\n"
            + "        return False\n"
            + "def wanted(r, e):\n"
            + "    if Requirement is not None:\n"
            + "        try:\n"
            + "            q = Requirement(r)\n"
            + "            return q.marker is not None and 'extra' in str(q.marker) and q.marker.evaluate({'extra': e}), q.name\n"
            + "        except Exception:\n"
            + "            pass\n"
            + "    hit = re.search(r'extra\\s*==\\s*[\"\\']' + re.escape(e) + r'[\"\\']', r)\n"
            + "    return hit is not None, re.split(r'[\\s\\[<>=!~;(]', r.strip(), maxsplit=1)[0]\n"
            + "for a in sys.argv[1:]:\n"
            + "    n, _, x = a.partition('[')\n"
            + "    if not has(n):\n"
            + "        missing.append(n)\n"
            + "        continue\n"
            + "    for e in [e.strip() for e in x.rstrip(']').split(',') if e.strip()]:\n"
            + "        for r in m.requires(n) or []:\n"
            + "            ok, d = wanted(r, e)\n"
            + "            if ok and d and not has(d) and d not in missing:\n"
            + "                missing.append(d)\n"
            + "print('missing:' + ' '.join(missing))\n";

    private ServerPackages() {
    }

    /** The specifiers as CHECK takes them: the name, with its extras kept and any version or marker dropped. */
    static List<String> checkArgs(String... specs) {
        List<String> out = new ArrayList<>();
        for (String s : specs) {
            String n = s.split("[<>=!~;\\s]", 2)[0].strip();
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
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
        cmd.addAll(checkArgs(specs));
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
