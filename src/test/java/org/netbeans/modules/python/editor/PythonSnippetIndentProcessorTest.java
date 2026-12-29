package org.netbeans.modules.python.editor;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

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

    private static String indent(String template, int base, int step) {
        return PythonSnippetIndentProcessor.indentTemplate(template, base, step, true, 8);
    }
}
