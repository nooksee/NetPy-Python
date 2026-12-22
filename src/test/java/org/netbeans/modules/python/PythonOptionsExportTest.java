package org.netbeans.modules.python;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class PythonOptionsExportTest {

    @Test public void registersTwoIndependentLocalizedItems() throws Exception {
        Element category = pythonExport();
        assertEquals("Python", label(category));
        assertEquals(List.of("LanguageTools", "InterpretersAndVariables"), names(category, "file"));
        assertEquals(List.of(), names(category, "folder"));
        assertEquals("Formatter, linters and language server", label(child(category, "file", "LanguageTools")));
        assertEquals("Interpreters and variables", label(child(category, "file", "InterpretersAndVariables")));
    }

    @Test public void eachItemMatchesOnlyItsUserDirectoryFiles() throws Exception {
        Element category = pythonExport();
        Pattern language = include(child(category, "file", "LanguageTools"));
        Pattern machine = include(child(category, "file", "InterpretersAndVariables"));
        List<String> settings = List.of(".pythonlsp/settings.json");
        List<String> interpreters = List.of(".pythonlsp/platforms.json", ".pythonlsp/envs.json");
        List<String> paths = List.of(".pythonlsp/settings.json", ".pythonlsp/platforms.json", ".pythonlsp/envs.json",
                ".pythonlsp/repos.json", ".pythonlsp/pylsp.log", ".pythonlsp/settings.json.bak",
                ".pythonlsp/platforms.json.bak", ".pythonlsp/envs.json.bak", ".pythonlsp/envsXjson",
                "config/.pythonlsp/settings.json", "config/.pythonlsp/platforms.json", "config/.pythonlsp/envs.json",
                "other/.pythonlsp/settings.json", ".pythonlsp/nested/envs.json", "pythonlsp/settings.json",
                "xpythonlsp/settings.json", "envs.json");
        assertEquals(settings, paths.stream().filter(p -> language.matcher(p).matches()).toList());
        assertEquals(interpreters, paths.stream().filter(p -> machine.matcher(p).matches()).toList());
    }

    private static Element pythonExport() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        try (var layer = PythonOptionsExportTest.class.getResourceAsStream("layer.xml")) {
            assertNotNull("Python module layer", layer);
            Element root = factory.newDocumentBuilder().parse(layer).getDocumentElement();
            return child(child(root, "folder", "OptionsExport"), "folder", "Python");
        }
    }

    private static Element child(Element parent, String tag, String name) {
        Element found = null;
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element entry && tag.equals(entry.getTagName()) && name.equals(entry.getAttribute("name"))) {
                assertNull("Duplicate " + name, found);
                found = entry;
            }
        }
        assertNotNull(parent.getAttribute("name") + "/" + name, found);
        return found;
    }

    private static List<String> names(Element parent, String tag) {
        var entries = new ArrayList<String>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element entry && tag.equals(entry.getTagName())) {
                entries.add(entry.getAttribute("name"));
            }
        }
        return entries;
    }

    private static String label(Element entry) {
        String reference = child(entry, "attr", "displayName").getAttribute("bundlevalue");
        int key = reference.indexOf('#');
        assertEquals("org.netbeans.modules.python.Bundle", reference.substring(0, key));
        return ResourceBundle.getBundle(reference.substring(0, key), Locale.ROOT).getString(reference.substring(key + 1));
    }

    private static Pattern include(Element entry) {
        return Pattern.compile(child(entry, "attr", "include").getAttribute("stringvalue"));
    }
}
