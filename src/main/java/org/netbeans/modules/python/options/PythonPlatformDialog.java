package org.netbeans.modules.python.options;

import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JButton;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.KeyStroke;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/** One modal entry point for Tools, the wizards and the Python status item. */
public final class PythonPlatformDialog {
    private PythonPlatformDialog() { }

    public static void showDialog() {
        if (!SwingUtilities.isEventDispatchThread()) {
            try { SwingUtilities.invokeAndWait(PythonPlatformDialog::showDialog); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (java.lang.reflect.InvocationTargetException ex) { Exceptions.printStackTrace(ex); }
            return;
        }
        new ManagerDialog().show();
    }

    static final class ManagerDialog {
        final PythonPlatformOptionsPanelController controller = new PythonPlatformOptionsPanelController();
        final PythonPlatformPanel panel = (PythonPlatformPanel) controller.getComponent(Lookup.EMPTY);
        final JLabel reason = new JLabel(" ");
        final JButton close = new JButton(Bundle.CTL_PlatformClose());
        final DialogDescriptor descriptor;
        Dialog dialog;
        boolean closed;

        @NbBundle.Messages({"CTL_PlatformManager=Python Platform Manager", "CTL_PlatformClose=Close",
            "CTL_PlatformDiscard={0}\nClose without saving the pending edits?",
            "CTL_PlatformSaveError=Cannot save Python platforms: {0}"})
        ManagerDialog() {
            JPanel content = new JPanel(new BorderLayout(8, 8));
            content.add(panel, BorderLayout.CENTER);
            content.add(reason, BorderLayout.SOUTH);
            descriptor = new DialogDescriptor(content, Bundle.CTL_PlatformManager(), true,
                    new Object[]{close}, close, DialogDescriptor.DEFAULT_ALIGN, null, event -> {
                        if (event.getSource() == close || event.getSource() == NotifyDescriptor.CLOSED_OPTION) { close(); }
                    });
            descriptor.setClosingOptions(new Object[0]);
            close.setEnabled(false);
            controller.addPropertyChangeListener(event -> {
                close.setEnabled(panel.isLoaded() || panel.hasLoadFailed());
                reason.setText(panel.isLoaded() ? " " : panel.validationMessage());
            });
        }

        boolean close() {
            if (closed) { return true; }
            if (!panel.isLoaded() && !panel.hasLoadFailed()) {
                reason.setText(panel.validationMessage());
                return false;
            }
            // A failed load can be dismissed, but must never overwrite the store.
            if (!panel.hasLoadFailed()) {
                if (!panel.valid()) {
                    reason.setText(panel.validationMessage());
                    Object answer = DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(
                            Bundle.CTL_PlatformDiscard(panel.validationMessage()), Bundle.CTL_PlatformManager(),
                            NotifyDescriptor.YES_NO_OPTION, NotifyDescriptor.WARNING_MESSAGE));
                    if (answer != NotifyDescriptor.YES_OPTION) { return false; }
                } else {
                    try { panel.store(); }
                    catch (RuntimeException ex) { reason.setText(Bundle.CTL_PlatformSaveError(ex.getMessage())); return false; }
                }
            }
            closed = true;
            if (dialog != null) { dialog.dispose(); }
            return true;
        }

        void show() {
            panel.load();
            dialog = DialogDisplayer.getDefault().createDialog(descriptor);
            if (dialog instanceof JDialog) {
                JDialog window = (JDialog) dialog;
                window.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
                window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                        .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closePlatforms");
                window.getRootPane().getActionMap().put("closePlatforms", new AbstractAction() {
                    @Override public void actionPerformed(ActionEvent event) { close(); }
                });
            }
            dialog.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) { close(); }
            });
            dialog.setMinimumSize(new Dimension(760, 540));
            dialog.pack();
            dialog.setLocationRelativeTo(dialog.getOwner());
            dialog.setVisible(true);
        }
    }
}
