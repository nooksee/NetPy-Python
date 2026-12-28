package org.netbeans.modules.python.editor;

import java.lang.reflect.InvocationTargetException;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import org.junit.Rule;
import org.junit.Test;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.netbeans.spi.editor.completion.CompletionProvider;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import static org.junit.Assert.*;

public class PythonTemplateCompletionTest {

    @Rule
    public final TestRuntime.IsolatedServices services = new TestRuntime.IsolatedServices();

    @Test
    public void wordInputAtTheCaretRequestsCompletion() throws Exception {
        onEditorThread(() -> {
            assertEquals(CompletionProvider.COMPLETION_QUERY_TYPE, query("tr", 2, "r"));
            assertEquals(CompletionProvider.COMPLETION_QUERY_TYPE, query("x.tr", 4, "tr"));
            assertEquals(CompletionProvider.COMPLETION_QUERY_TYPE, query("  π2", 4, "2"));
            assertEquals(CompletionProvider.COMPLETION_QUERY_TYPE, query("_name", 5, "e"));
        });
    }

    @Test
    public void whitespaceAndNewlinesDoNotRequestCompletion() throws Exception {
        onEditorThread(() -> {
            assertEquals("space after a word", 0, query("tr ", 3, " "));
            assertEquals("line break after a word", 0, query("pass\n", 5, "\n"));
            assertEquals("newline and inserted indent", 0, query("if True:\n    ", 13, "\n    "));
            assertEquals("tab after a word", 0, query("tr\t", 3, "\t"));
            assertEquals("multiline insertion", 0, query("x\ntr", 4, "\ntr"));
        });
    }

    @Test
    public void emptyOrUnrelatedCaretContextDoesNotRequestCompletion() throws Exception {
        onEditorThread(() -> {
            assertEquals("empty input", 0, query("tr", 2, ""));
            assertEquals("empty prefix at document start", 0, query("tr", 0, "t"));
            assertEquals("different text before the caret", 0, query("tr", 1, "r"));
            assertEquals("number, not a word", 0, query("12", 2, "2"));
            assertEquals("punctuation, not a word", 0, query("x.", 2, "."));
        });
    }

    @Test
    public void explicitCompletionStillCreatesATaskAtAnEmptyCaret() throws Exception {
        onEditorThread(() -> {
            var provider = new PythonTemplateCompletion();
            assertNotNull(provider.createTask(CompletionProvider.COMPLETION_QUERY_TYPE, new JTextPane()));
        });
    }

    private static void onEditorThread(Runnable test) throws Exception {
        Lookup lookup = Lookup.getDefault();
        try {
            SwingUtilities.invokeAndWait(() -> Lookups.executeWith(lookup, test));
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof AssertionError failure) {
                throw failure;
            }
            throw ex;
        }
    }

    private static int query(String text, int caret, String typed) {
        var editor = new JTextPane();
        editor.setText(text);
        editor.setCaretPosition(caret);
        return new PythonTemplateCompletion().getAutoQueryTypes(editor, typed);
    }
}
