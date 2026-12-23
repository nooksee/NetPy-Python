package org.netbeans.modules.python.options;

import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JButton;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Scrollable;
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

    static Rectangle usableBounds(Rectangle screen, Insets insets) {
        return new Rectangle(screen.x + insets.left, screen.y + insets.top,
                Math.max(1, screen.width - insets.left - insets.right),
                Math.max(1, screen.height - insets.top - insets.bottom));
    }

    static Rectangle openingBounds(Rectangle usable, Rectangle owner) {
        int width = Math.min(760, usable.width);
        int height = Math.min(700, usable.height);
        Rectangle anchor = owner != null ? owner : usable;
        int x = anchor.x + (anchor.width - width) / 2;
        int y = anchor.y + (anchor.height - height) / 2;
        return new Rectangle(
                Math.max(usable.x, Math.min(x, usable.x + usable.width - width)),
                Math.max(usable.y, Math.min(y, usable.y + usable.height - height)),
                width, height);
    }

    // NetBeans supplies the scroll pane around the descriptor message. Track
    // that viewport down to the layout minimum instead of nesting a scroller.
    private static final class ManagerView extends JPanel implements Scrollable {
        ManagerView(PythonPlatformPanel panel) {
            super(new BorderLayout());
            add(panel, BorderLayout.CENTER);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public boolean getScrollableTracksViewportWidth() {
            return getParent() != null && getParent().getWidth() >= getMinimumSize().width;
        }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() >= getMinimumSize().height;
        }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int axis, int direction) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int axis, int direction) {
            return Math.max(16, (axis == javax.swing.SwingConstants.HORIZONTAL ? visible.width : visible.height) - 16);
        }
    }

    static final class ManagerDialog {
        final PythonPlatformOptionsPanelController controller = new PythonPlatformOptionsPanelController();
        final PythonPlatformPanel panel = (PythonPlatformPanel) controller.getComponent(Lookup.EMPTY);
        final JLabel reason = new JLabel(" ");
        final JButton close = new JButton(Bundle.CTL_PlatformClose());
        final DialogDescriptor descriptor;
        Dialog dialog;
        boolean closed;

        @NbBundle.Messages({"CTL_PlatformManager=Python Interpreters", "CTL_PlatformClose=Close",
            "CTL_PlatformDiscard={0}\nClose without saving the pending edits?",
            "CTL_PlatformSaveError=Cannot save Python interpreters: {0}"})
        ManagerDialog() {
            JPanel content = new ManagerView(panel);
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
            dialog.pack();
            Window owner = dialog.getOwner();
            boolean visibleOwner = owner != null && owner.isShowing();
            GraphicsConfiguration screen = visibleOwner ? owner.getGraphicsConfiguration()
                    : dialog.getGraphicsConfiguration();
            Rectangle usable = usableBounds(screen.getBounds(), Toolkit.getDefaultToolkit().getScreenInsets(screen));
            dialog.setMinimumSize(new Dimension(Math.min(760, usable.width), Math.min(540, usable.height)));
            dialog.setBounds(openingBounds(usable, visibleOwner ? owner.getBounds() : null));
            dialog.setVisible(true);
        }
    }
}
