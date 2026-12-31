package org.netbeans.modules.python.editor;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class PythonSnippetIndentProcessorTest {

    @Test
    public void nestedLoopBodiesStayInsideTheirLoops() {
        assertEquals("for ${item} in ${items}:\n        ${cursor}pass",
                indent("for ${item} in ${items}:\n    ${cursor}pass", 4, 4));
        assertEquals("for ${i}, ${item} in enumerate(${items}):\n        ${cursor}pass",
                indent("for ${i}, ${item} in enumerate(${items}):\n    ${cursor}pass", 4, 4));
    }

    @Test
    public void propertyMethodsAndDecoratorsStayInClass() {
        String getter = "@property\ndef ${name}(self):\n    return ${cursor}None";
        String setter = "\n\n@${name}.setter\ndef ${name}(self, value):\n    pass";
        String deleter = "\n\n@${name}.deleter\ndef ${name}(self):\n    pass";
        String getterInClass = "@property\n    def ${name}(self):\n        return ${cursor}None";
        String setterInClass = "\n\n    @${name}.setter\n    def ${name}(self, value):\n        pass";
        String deleterInClass = "\n\n    @${name}.deleter\n    def ${name}(self):\n        pass";
        assertEquals(getterInClass, indent(getter, 4, 4));
        assertEquals(getterInClass + setterInClass, indent(getter + setter, 4, 4));
        assertEquals(getterInClass + setterInClass + deleterInClass, indent(getter + setter + deleter, 4, 4));
    }

    @Test
    public void indentationWidthIsTakenFromTheEditor() {
        assertEquals("if __name__ == \"__main__\":\n  ${cursor}pass",
                indent("if __name__ == \"__main__\":\n    ${cursor}pass", 0, 2));
        assertEquals("for item in items:\n      ${cursor}pass",
                indent("for item in items:\n    ${cursor}pass", 4, 2));
    }

    @Test
    public void respectsTabsAndTheirWidth() {
        assertEquals("if ready:\n\t\t${cursor}pass",
                PythonSnippetIndentProcessor.indentTemplate("if ready:\n    ${cursor}pass", 8, 8, false, 8));
        assertEquals("if ready:\n\t  ${cursor}pass",
                PythonSnippetIndentProcessor.indentTemplate("if ready:\n    ${cursor}pass", 4, 2, false, 4));
    }

    @Test
    public void preservesTheFirstLineAlignmentAndEmptyLines() {
        assertEquals("call(\n        first,\n         second,\n\n    )\n",
                indent("call(\n    first,\n     second,\n  \n)\n", 4, 4));
        assertEquals("value = ${cursor}None", indent("value = ${cursor}None", 4, 2));
    }

    @Test
    public void shippedFinalCaretDoesNotIndentAfterACompleteStatement() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        try (InputStream resource = getClass().getResourceAsStream(
                "/org/netbeans/modules/python/Pythontemplates.xml")) {
            assertNotNull("Shipped Python code templates", resource);
            NodeList templates = factory.newDocumentBuilder().parse(resource)
                    .getElementsByTagName("codetemplate");
            List<String> misplaced = new ArrayList<>();
            int checked = 0;
            for (int i = 0; i < templates.getLength(); i++) {
                Element template = (Element) templates.item(i);
                if ("true".equals(template.getAttribute("remove"))) {
                    continue;
                }
                String code = template.getElementsByTagName("code").item(0).getTextContent();
                String[] lines = code.replaceAll("\\$\\{no-(?:indent|format)[^}]*}", "")
                        .stripTrailing().split("\\R");
                String caret = lines[lines.length - 1];
                if (lines.length < 2 || !"${cursor}".equals(caret.strip())) {
                    continue;
                }
                int previous = lines.length - 2;
                while (previous > 0 && lines[previous].isBlank()) {
                    previous--;
                }
                String statement = lines[previous];
                checked++;
                // Compare authored depth, not the user's tab or indentation settings.
                // A suite header is the one case where a deeper caret starts a body.
                if (!statement.stripTrailing().endsWith(":")
                        && templateIndent(caret) > templateIndent(statement)) {
                    misplaced.add(template.getAttribute("abbreviation"));
                }
            }
            assertTrue("Expected standalone final caret lines in the shipped templates", checked > 0);
            assertTrue("Final caret indented after a complete statement: " + misplaced, misplaced.isEmpty());
        }
    }

    private static int templateIndent(String line) {
        int columns = 0;
        for (int i = 0; i < line.length(); i++) {
            switch (line.charAt(i)) {
                case ' ' -> columns++;
                case '\t' -> columns += 8 - columns % 8;
                default -> {
                    return columns;
                }
            }
        }
        return columns;
    }

    private static String indent(String template, int base, int step) {
        return PythonSnippetIndentProcessor.indentTemplate(template, base, step, true, 8);
    }
}
