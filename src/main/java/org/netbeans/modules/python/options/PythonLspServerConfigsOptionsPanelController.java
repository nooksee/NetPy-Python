package org.netbeans.modules.python.options;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;

@OptionsPanelController.TopLevelRegistration(
        id = "PythonOptions",
        categoryName = "#OptionsCategory_Name_PythonOptions",
        iconBase = "org/netbeans/modules/python/python32.png",
        keywords = "#OptionsCategory_Keywords_PythonOptions",
        keywordsCategory = "PythonOptions",
        position = 605
)
@org.openide.util.NbBundle.Messages({
    "OptionsCategory_Name_PythonOptions=Python",
    "OptionsCategory_Keywords_PythonOptions=Python, PyLspServer"
})
public final class PythonLspServerConfigsOptionsPanelController
        extends OptionsPanelController {

    private PythonLspServerConfigsPanel panel;
    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);
    private boolean changed;

    @Override
    public void update() {
        if (!changed) { getPanel().load(); }
    }

    @Override
    public void applyChanges() {
        SwingUtilities.invokeLater(() -> {
            if (getPanel().store()) {
                changed = false;
                pcs.firePropertyChange(PROP_CHANGED, true, false);
            }
        });
    }

    @Override
    public void cancel() {
        changed = false; // The next update reloads; no staged text was persisted.
    }

    @Override
    public boolean isValid() {
        return getPanel().valid();
    }

    @Override
    public boolean isChanged() {
        return changed;
    }

    @Override
    public HelpCtx getHelpCtx() {
        return null; // new HelpCtx("...ID") if you have a help set
    }

    @Override
    public JComponent getComponent(Lookup masterLookup) {
        return getPanel();
    }

    @Override
    public void addPropertyChangeListener(PropertyChangeListener l) {
        pcs.addPropertyChangeListener(l);
    }

    @Override
    public void removePropertyChangeListener(PropertyChangeListener l) {
        pcs.removePropertyChangeListener(l);
    }

    private PythonLspServerConfigsPanel getPanel() {
        if (panel == null) {
            panel = new PythonLspServerConfigsPanel(this);
        }
        return panel;
    }

    void changed() {
        if (!changed) {
            changed = true;
            pcs.firePropertyChange(OptionsPanelController.PROP_CHANGED, false, true);
        }
        pcs.firePropertyChange(OptionsPanelController.PROP_VALID, null, null);
    }

}
