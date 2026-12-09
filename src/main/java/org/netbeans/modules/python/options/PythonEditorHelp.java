package org.netbeans.modules.python.options;

import java.awt.Dimension;
import java.io.IOException;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Exceptions;
import org.openide.util.HelpCtx;
import org.openide.util.NbBundle.Messages;
import org.openide.util.lookup.ServiceProvider;

@Messages("CTL_PythonEditorHelpTitle=Python Editor Help")
@ServiceProvider(service=HelpCtx.Displayer.class)
public final class PythonEditorHelp implements HelpCtx.Displayer {
    static final String ID = "org.netbeans.modules.python.editor.options";

    @Override public boolean display(HelpCtx context) {
        if (!ID.equals(context.getHelpID())) { return false; }
        if (SwingUtilities.isEventDispatchThread()) { showHelp(); }
        else { SwingUtilities.invokeLater(PythonEditorHelp::showHelp); }
        return true;
    }

    static void showHelp() {
        try {
            JEditorPane text = new JEditorPane(PythonEditorHelp.class.getResource("PythonEditorHelp.html"));
            text.setEditable(false); text.setCaretPosition(0);
            JScrollPane scroll = new JScrollPane(text); scroll.setPreferredSize(new Dimension(640, 480));
            DialogDisplayer.getDefault().notify(new NotifyDescriptor(scroll, Bundle.CTL_PythonEditorHelpTitle(),
                    NotifyDescriptor.DEFAULT_OPTION, NotifyDescriptor.PLAIN_MESSAGE,
                    new Object[]{NotifyDescriptor.OK_OPTION}, NotifyDescriptor.OK_OPTION));
        } catch (IOException ex) { Exceptions.printStackTrace(ex); }
    }
}
