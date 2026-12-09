package org.netbeans.modules.python;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import static org.junit.Assert.assertTrue;

/** Check raw names before a filesystem merge can discard them, then scoped positions. */
public class PythonRegistrationOrderTest {
    private static final Path SOURCE = Path.of("src/main/resources/org/netbeans/modules/python/layer.xml");
    private static final Path GENERATED = Path.of("target/classes/META-INF/generated-layer.xml");

    private static Element layer(Path path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        var builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        return builder.parse(path.toFile()).getDocumentElement();
    }

    private static void read(Element folder, String parent, Map<String, Element> entries, List<String> duplicates) {
        for (Node child = folder.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element)) { continue; }
            Element entry = (Element) child;
            if (!entry.getTagName().equals("file") && !entry.getTagName().equals("folder")) { continue; }
            String path = parent.isEmpty() ? entry.getAttribute("name") : parent + "/" + entry.getAttribute("name");
            if (entries.containsKey(path) && entry.getTagName().equals("file")) { duplicates.add(path); }
            // Folder contributions merge: a later empty folder does not erase attributes.
            Element previous = entries.get(path);
            if (previous == null || !position(entry).isEmpty() || position(previous).isEmpty()) {
                entries.put(path, entry);
            }
            if (entry.getTagName().equals("folder")) { read(entry, path, entries, duplicates); }
        }
    }

    private static boolean scoped(String path) {
        int slash = path.lastIndexOf('/');
        String parent = slash < 0 ? "" : path.substring(0, slash);
        return path.equals("Menu/Window/Interactive Python Interpreters")
                || parent.equals("Menu/Window/Interactive Python Interpreters")
                || parent.equals("Editors/text/x-python/Popup")
                || parent.equals("Loaders/text/x-python/Actions")
                || parent.equals("Editors/GlyphGutterActions")
                || parent.equals("Editors/text/x-python/CompletionProviders")
                || (parent.startsWith("Projects/") && parent.endsWith("/Actions"))
                || parent.equals("OptionsDialog/PythonOptions")
                || path.equals("OptionsDialog/PythonOptions.instance")
                || path.equals("Templates/Python") || path.equals("Templates/Project/Python")
                || parent.equals("Windows2/Modes/output")
                || (parent.equals("Services/MIMEResolver") && path.contains("PythonDataObject"));
    }

    private static String position(Element entry) {
        for (Node child = entry.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element) {
                Element attr = (Element) child;
                if (attr.getTagName().equals("attr") && attr.getAttribute("name").equals("position")) {
                    return attr.getAttribute("intvalue");
                }
            }
        }
        return "";
    }

    @Test public void rawNamesAreUniqueBeforeMerge() throws Exception {
        List<String> duplicates = new ArrayList<>();
        read(layer(SOURCE), "", new HashMap<>(), duplicates);
        read(layer(GENERATED), "", new HashMap<>(), duplicates);
        assertTrue("duplicate raw registration names: " + duplicates, duplicates.isEmpty());
    }

    @Test public void scopedEntriesHavePositionsWithoutSiblingTies() throws Exception {
        Map<String, Element> entries = new HashMap<>();
        List<String> duplicates = new ArrayList<>();
        read(layer(SOURCE), "", entries, duplicates);
        read(layer(GENERATED), "", entries, duplicates);
        List<String> findings = new ArrayList<>();
        Map<String, Map<String, String>> siblings = new HashMap<>();
        int checked = 0;
        for (String path : new java.util.TreeSet<>(entries.keySet())) {
            if (!scoped(path)) { continue; }
            checked++;
            String value = position(entries.get(path));
            if (value.isEmpty()) { findings.add("missing: " + path); continue; }
            Integer.parseInt(value);
            String parent = path.substring(0, path.lastIndexOf('/'));
            String previous = siblings.computeIfAbsent(parent, key -> new HashMap<>()).putIfAbsent(value, path);
            if (previous != null) { findings.add("tie " + value + ": " + previous + " / " + path); }
        }
        assertTrue("no scoped registrations were read", checked > 0);
        assertTrue("registration ordering findings: " + findings, findings.isEmpty());
    }
    @Test public void fileOpenPrecedesRunAndEditorRunStaysFirst() throws Exception {
        Map<String, Element> entries = new HashMap<>();
        List<String> duplicates = new ArrayList<>();
        read(layer(SOURCE), "", entries, duplicates);
        read(layer(GENERATED), "", entries, duplicates);
        String loader = "Loaders/text/x-python/Actions/";
        String editor = "Editors/text/x-python/Popup/";
        String standalone = "org-netbeans-modules-python-RunAction.shadow";
        String open = "org-openide-actions-OpenAction.shadow";
        List<String> fileActions = orderedChildren(entries, loader);
        assertTrue("file Open first, followed immediately by the two Run routes: " + fileActions,
                fileActions.subList(0, 3).equals(List.of(open, standalone, "RunFile.shadow")));
        assertTrue("Run routes stay before the existing Open separator",
                Integer.parseInt(position(entries.get(loader + "RunFile.shadow"))) < 200);
        List<String> editorActions = orderedChildren(entries, editor);
        assertTrue("editor Run routes stay first: " + editorActions,
                editorActions.subList(0, 2).equals(List.of(standalone, "RunFile.shadow")));
    }

    private static List<String> orderedChildren(Map<String, Element> entries, String folder) {
        return entries.keySet().stream()
                .filter(path -> path.startsWith(folder) && path.indexOf('/', folder.length()) < 0)
                .sorted(java.util.Comparator.comparingInt(path -> Integer.parseInt(position(entries.get(path)))))
                .map(path -> path.substring(folder.length())).collect(java.util.stream.Collectors.toList());
    }
}
