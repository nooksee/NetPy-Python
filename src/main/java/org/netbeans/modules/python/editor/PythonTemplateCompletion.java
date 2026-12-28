package org.netbeans.modules.python.editor;

import java.awt.EventQueue;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.Collection;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.StyledDocument;
import org.netbeans.api.editor.completion.Completion;
import org.netbeans.api.editor.mimelookup.MimeRegistration;
import org.netbeans.lib.editor.codetemplates.CodeTemplateCompletionItem;
import org.netbeans.lib.editor.codetemplates.api.CodeTemplate;
import org.netbeans.lib.editor.codetemplates.api.CodeTemplateManager;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.options.PythonEditorSettings;
import org.netbeans.spi.editor.completion.CompletionProvider;
import org.netbeans.spi.editor.completion.CompletionResultSet;
import org.netbeans.spi.editor.completion.CompletionTask;
import org.netbeans.spi.editor.completion.support.AsyncCompletionQuery;
import org.netbeans.spi.editor.completion.support.AsyncCompletionTask;
import org.openide.util.Exceptions;

/**
 *
 * @author albilu
 */
@MimeRegistration(mimeType = PythonUtility.PYTHON_MIME_TYPE, service = CompletionProvider.class, position = 900)
public class PythonTemplateCompletion implements CompletionProvider {

    private static final Object AUTO_REQUEST = new Object();

    @Override
    public CompletionTask createTask(int queryType, JTextComponent component) {
        AutoPopup previous = autoPopup(component);
        if (queryType != COMPLETION_QUERY_TYPE && !(queryType == COMPLETION_ALL_QUERY_TYPE && previous != null)) {
            return null;
        }
        boolean automatic = component.getClientProperty(AUTO_REQUEST) == EventQueue.getCurrentEvent()
                && component.getClientProperty(AUTO_REQUEST) != null;
        component.putClientProperty(AUTO_REQUEST, null);
        if (previous != null) {
            previous.detach();
        }
        if (automatic && component.isFocusOwner()) {
            new AutoPopup(component).attach();
        }
        return new AsyncCompletionTask(new AsyncCompletionQuery() {
            @Override
            protected void query(CompletionResultSet completionResultSet,
                    Document document, int caretOffset) {

                String filter = null;
                int startOffset = caretOffset - 1;

                try {
                    if (automatic) {
                        filter = wordPrefix(document, caretOffset);
                        if (filter.isEmpty()) {
                            completionResultSet.finish();
                            return;
                        }
                    } else {
                        final StyledDocument bDoc = (StyledDocument) document;
                        final int lineStartOffset = getRowFirstNonWhite(bDoc, caretOffset);
                        final char[] line = bDoc.getText(lineStartOffset, caretOffset - lineStartOffset).toCharArray();
                        final int whiteOffset = indexOfWhite(line);
                        filter = new String(line, whiteOffset + 1, line.length - whiteOffset - 1);
                        if (whiteOffset > 0) {
                            startOffset = lineStartOffset + whiteOffset + 1;
                        } else {
                            startOffset = lineStartOffset;
                        }
                    }
                } catch (BadLocationException ex) {
                    Exceptions.printStackTrace(ex);
                    completionResultSet.finish();
                    return;
                }

                Collection<? extends CodeTemplate> codeTemplates = CodeTemplateManager.get(document).getCodeTemplates();
                for (CodeTemplate codeTemplate : codeTemplates) {
                    if (codeTemplate.getAbbreviation().startsWith(filter)) {
                        completionResultSet.addItem(new CodeTemplateCompletionItem(codeTemplate, true));
                    }

                }
                completionResultSet.finish();
            }
        }, component);
    }

    static int getRowFirstNonWhite(StyledDocument doc, int offset)
            throws BadLocationException {
        Element lineElement = doc.getParagraphElement(offset);
        int start = lineElement.getStartOffset();
        while (start + 1 < lineElement.getEndOffset()) {
            try {
                if (doc.getText(start, 1).charAt(0) != ' ') {
                    break;
                }
            } catch (BadLocationException ex) {
                throw (BadLocationException) new BadLocationException(
                        "calling getText(" + start + ", " + (start + 1)
                        + ") on doc of length: " + doc.getLength(), start
                ).initCause(ex);
            }
            start++;
        }
        return start;
    }

    static int indexOfWhite(char[] line) {
        int i = line.length;
        while (--i > -1) {
            final char c = line[i];
            if (Character.isWhitespace(c)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int getAutoQueryTypes(JTextComponent component, String typedText) {
        if (isWordInput(component, typedText) && PythonEditorSettings.getDefault().automaticCompletion()) {
            // NetBeans creates the automatic task in the same event as this typing callback.
            // A later explicit request must not inherit this marker.
            var event = EventQueue.getCurrentEvent();
            component.putClientProperty(AUTO_REQUEST, event);
            EventQueue.invokeLater(() -> {
                if (component.getClientProperty(AUTO_REQUEST) == event) {
                    component.putClientProperty(AUTO_REQUEST, null);
                }
            });
            return COMPLETION_QUERY_TYPE;
        }
        AutoPopup popup = autoPopup(component);
        if (popup != null) {
            popup.dismiss();
        }
        return 0;
    }

    private static boolean isWordInput(JTextComponent component, String typedText) {
        if (typedText.isEmpty() || !typedText.codePoints().allMatch(PythonTemplateCompletion::wordPart)) {
            return false;
        }
        try {
            return wordPrefix(component.getDocument(), component.getCaretPosition()).endsWith(typedText);
        } catch (BadLocationException ex) {
            return false;
        }
    }

    private static String wordPrefix(Document document, int offset) throws BadLocationException {
        Element lines = document.getDefaultRootElement();
        int lineStart = lines.getElement(lines.getElementIndex(offset)).getStartOffset();
        String line = document.getText(lineStart, offset - lineStart);
        int start = line.length();
        while (start > 0) {
            int ch = line.codePointBefore(start);
            if (!wordPart(ch)) {
                break;
            }
            start -= Character.charCount(ch);
        }
        if (start == line.length()) {
            return "";
        }
        int first = line.codePointAt(start);
        return first == '_' || Character.isUnicodeIdentifierStart(first) ? line.substring(start) : "";
    }

    private static boolean wordPart(int ch) {
        return Character.isUnicodeIdentifierPart(ch) && !Character.isIdentifierIgnorable(ch);
    }

    private static AutoPopup autoPopup(JTextComponent component) {
        return (AutoPopup) component.getClientProperty(AutoPopup.class);
    }

    // The completion listener would consume Enter before the editor could insert the newline.
    // Dismiss only a typing-triggered list, before that listener runs, and leave the key untouched.
    private static final class AutoPopup extends FocusAdapter implements KeyEventDispatcher {
        private final JTextComponent editor;
        private final KeyboardFocusManager keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();

        AutoPopup(JTextComponent editor) {
            this.editor = editor;
        }

        void attach() {
            editor.putClientProperty(AutoPopup.class, this);
            editor.addFocusListener(this);
            keyboard.addKeyEventDispatcher(this);
        }

        void detach() {
            keyboard.removeKeyEventDispatcher(this);
            editor.removeFocusListener(this);
            editor.putClientProperty(AutoPopup.class, null);
        }

        void dismiss() {
            detach();
            Completion.get().hideCompletion();
            Completion.get().hideDocumentation();
        }

        @Override
        public void focusLost(FocusEvent event) {
            detach();
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getComponent() == editor
                    && (event.getModifiersEx() & ~(KeyEvent.SHIFT_DOWN_MASK)) == 0
                    && ((event.getID() == KeyEvent.KEY_PRESSED
                    && (event.getKeyCode() == KeyEvent.VK_ENTER || event.getKeyCode() == KeyEvent.VK_SPACE))
                    || (event.getID() == KeyEvent.KEY_TYPED && Character.isWhitespace(event.getKeyChar())))) {
                dismiss();
            }
            return false;
        }
    }

}
