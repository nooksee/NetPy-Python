package org.netbeans.modules.python.editor;

import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import org.netbeans.api.editor.mimelookup.MimeRegistration;
import org.netbeans.lib.editor.codetemplates.spi.CodeTemplateInsertRequest;
import org.netbeans.lib.editor.codetemplates.spi.CodeTemplateParameter;
import org.netbeans.lib.editor.codetemplates.spi.CodeTemplateProcessor;
import org.netbeans.lib.editor.codetemplates.spi.CodeTemplateProcessorFactory;
import org.netbeans.modules.editor.indent.api.IndentUtils;
import org.netbeans.modules.python.PythonUtility;
import org.openide.util.Exceptions;

@MimeRegistration(mimeType = PythonUtility.PYTHON_MIME_TYPE, service = CodeTemplateProcessorFactory.class)
public final class PythonSnippetIndentProcessor implements CodeTemplateProcessorFactory {

    private static final String RELATIVE_INDENT_HINT = "netpy-relative-indent";
    private static final String PRESERVE_LITERAL_INDENT_HINT = "netpy-preserve-literal-indent";
    private static final int TEMPLATE_INDENT = 4;

    @Override
    public CodeTemplateProcessor createProcessor(CodeTemplateInsertRequest request) {
        return new Processor(request);
    }

    private record Processor(CodeTemplateInsertRequest request) implements CodeTemplateProcessor {

        @Override
        public void updateDefaultValues() {
            CodeTemplateParameter noIndent = request.getMasterParameter(CodeTemplateParameter.NO_INDENT_PARAMETER_NAME);
            if (noIndent == null || !"true".equals(noIndent.getHints().get(RELATIVE_INDENT_HINT))) {
                return;
            }
            // For a template made entirely of a multiline string, continuation spacing is string data.
            if ("true".equals(noIndent.getHints().get(PRESERVE_LITERAL_INDENT_HINT))) {
                return;
            }
            JTextComponent editor = request.getComponent();
            Document document = editor.getDocument();
            try {
                // The template's text region has not been positioned during updateDefaultValues.
                int line = IndentUtils.lineStartOffset(document, editor.getSelectionStart());
                int base = IndentUtils.lineIndent(document, line);
                request.setParametrizedText(indentTemplate(request.getParametrizedText(), base,
                        IndentUtils.indentLevelSize(document), IndentUtils.isExpandTabs(document),
                        IndentUtils.tabSize(document)));
            } catch (BadLocationException ex) {
                Exceptions.printStackTrace(ex);
            }
        }

        @Override
        public void parameterValueChanged(CodeTemplateParameter parameter, boolean typingChange) {
        }

        @Override
        public void release() {
        }
    }

    static String indentTemplate(String text, int base, int step, boolean expandTabs, int tabSize) {
        String[] lines = text.split("\n", -1);
        StringBuilder result = new StringBuilder(lines[0]);
        // The first line starts at the editor insertion point. Only continuation lines need a prefix.
        for (int i = 1; i < lines.length; i++) {
            result.append('\n');
            String line = lines[i];
            if (line.isBlank()) {
                continue;
            }
            int leading = 0;
            while (leading < line.length() && line.charAt(leading) == ' ') {
                leading++;
            }
            int columns = base + (leading / TEMPLATE_INDENT) * step + leading % TEMPLATE_INDENT;
            result.append(IndentUtils.createIndentString(columns, expandTabs, tabSize));
            result.append(line, leading, line.length());
        }
        return result.toString();
    }
}
