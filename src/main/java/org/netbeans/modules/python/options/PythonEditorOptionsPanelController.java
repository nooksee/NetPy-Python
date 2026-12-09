package org.netbeans.modules.python.options;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbBundle.Messages;

@Messages({
    "CTL_PythonFormatting=Python formatter", "CTL_PythonHints=Python language server hints",
    "CTL_PythonFormatter=Formatter", "CTL_PythonLineLength=Line length",
    "CTL_PythonSort=Sort imports on Format", "CTL_PythonEditorHelp=Help",
    "CTL_PythonNone=None", "CTL_PythonCustom=Custom / legacy (use Configs)",
    "CTL_PythonFormatterTip=Project configuration can override server defaults. See Help for Ruff and restart behavior.",
    "# {0} - validation or write error",
    "CTL_PythonSettingsApplyError=Python settings were not applied: {0}"
})
abstract class PythonEditorOptionsPanelController extends OptionsPanelController {
    private final boolean formatting;
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private final Map<String, JCheckBox> linters = new LinkedHashMap<>();
    private final Map<String, Boolean> initialLinters = new LinkedHashMap<>();
    private JPanel panel;
    private JComboBox<String> formatter;
    private JSpinner line;
    private JCheckBox sort;
    private JLabel error;
    private PythonEditorSettings.Snapshot snapshot;
    private String initialFormatter;
    private int initialLine;
    private PythonHintsPanel hints;
    private String initialSeverity;
    private boolean initialSort, loading, changed;

    PythonEditorOptionsPanelController(boolean formatting) { this.formatting = formatting; }

    private JPanel panel() {
        if (panel != null) { return panel; }
        panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        panel.setName(formatting ? Bundle.CTL_PythonFormatting() : Bundle.CTL_PythonHints());
        JPanel controls = new JPanel(new GridLayout(0, 2, 8, 8));
        if (formatting) {
            formatter = new JComboBox<>(new String[]{"Ruff", "Black", Bundle.CTL_PythonNone(), Bundle.CTL_PythonCustom()});
            formatter.setName("python-formatter");
            line = new JSpinner(new SpinnerNumberModel(88, 1, 10000, 1)); line.setName("python-line-length");
            sort = new JCheckBox(Bundle.CTL_PythonSort()); sort.setName("python-sort-imports");
            controls.add(new JLabel(Bundle.CTL_PythonFormatter())); controls.add(formatter);
            controls.add(new JLabel(Bundle.CTL_PythonLineLength())); controls.add(line);
            controls.add(sort); controls.add(new JLabel());
            formatter.addActionListener(event -> {
                if (!loading && snapshot != null) {
                    loading = true;
                    line.setValue(PythonFormattingSettings.lineLength(PythonFormattingSettings.effective(snapshot), selectedFormatter()));
                    loading = false;
                }
                updateEnabled(); edited();
            });
            formatter.setToolTipText(Bundle.CTL_PythonFormatterTip());
            line.addChangeListener(event -> edited());
            sort.addActionListener(event -> edited());
        } else {
            for (String name : PythonHintsSettings.TOOLS) {
                JCheckBox checkbox = new JCheckBox("pylsp_mypy".equals(name) ? "Mypy" : name);
                checkbox.setName("python-hint-" + name); checkbox.addActionListener(event -> edited());
                linters.put(name, checkbox);
            }
            hints = new PythonHintsPanel(linters, this::edited);
        }
        JPanel north = new JPanel(new BorderLayout(8, 8));
        north.add(controls, BorderLayout.NORTH);
        panel.add(formatting ? north : hints, formatting ? BorderLayout.NORTH : BorderLayout.CENTER);
        error = new JLabel(" "); error.setForeground(Color.RED); error.setName("python-settings-error");
        JPanel footer = new JPanel(new BorderLayout(8, 8));
        JButton help = new JButton(Bundle.CTL_PythonEditorHelp()); help.setName("python-editor-help");
        help.addActionListener(event -> PythonEditorHelp.showHelp());
        footer.add(error, BorderLayout.CENTER); footer.add(help, BorderLayout.LINE_END);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private String selectedFormatter() {
        return new String[]{"ruff", "black", "none", "custom"}[formatter.getSelectedIndex()];
    }

    private void updateEnabled() {
        if (formatting) {
            String active = selectedFormatter();
            line.setEnabled("ruff".equals(active) || "black".equals(active));
            sort.setEnabled(!"custom".equals(active));
        }
    }

    @Override public void update() {
        panel();
        if (changed) { return; } // Switching Editor pages must preserve staged controls.
        loading = true;
        try {
            snapshot = PythonEditorSettings.getDefault().read();
            ObjectNode effective = PythonFormattingSettings.effective(snapshot);
            if (formatting) {
                initialFormatter = PythonFormattingSettings.formatter(effective);
                formatter.setSelectedIndex(java.util.List.of("ruff", "black", "none", "custom").indexOf(initialFormatter));
                initialLine = PythonFormattingSettings.lineLength(effective, initialFormatter); line.setValue(initialLine);
                initialSort = PythonFormattingSettings.sort(effective, initialFormatter); sort.setSelected(initialSort);
                updateEnabled();
            } else {
                linters.forEach((name, box) -> {
                    boolean enabled = PythonFormattingSettings.enabled(effective, name,
                            "pylsp_mypy".equals(name));
                    box.setSelected(enabled); initialLinters.put(name, enabled);
                });
                initialSeverity = PythonHintsSettings.severity(effective);
                hints.loadSeverity(initialSeverity);
            }
            error.setText(" ");
        } catch (IOException ex) {
            snapshot = null; error.setText(ex.getMessage());
        } finally { loading = false; }
        changed = false;
    }

    private void edited() {
        if (loading) { return; }
        boolean previous = changed;
        changed = snapshot != null && (formatting ? !Objects.equals(initialFormatter, selectedFormatter())
                || initialLine != ((Number) line.getValue()).intValue()
                || initialSort != sort.isSelected() : !Objects.equals(initialSeverity, hints.severity())
                || linters.entrySet().stream().anyMatch(entry ->
                        initialLinters.get(entry.getKey()) != entry.getValue().isSelected()));
        changes.firePropertyChange(PROP_CHANGED, previous, changed);
        changes.firePropertyChange(PROP_VALID, null, null);
    }

    @Override public void applyChanges() {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(this::applyChanges); return; }
        if (!changed || snapshot == null) { return; }
        try {
            ObjectNode values;
            if (formatting) {
                line.commitEdit();
                String active = selectedFormatter();
                boolean selected = !Objects.equals(initialFormatter, active);
                values = PythonFormattingSettings.edit(snapshot, selected ? active : null,
                        selected || initialLine != ((Number) line.getValue()).intValue() ? ((Number) line.getValue()).intValue() : null,
                        null,
                        selected || initialSort != sort.isSelected() ? sort.isSelected() : null);
            } else {
                Map<String, Boolean> enabled = new LinkedHashMap<>();
                for (var entry : linters.entrySet()) {
                    if (initialLinters.get(entry.getKey()) != entry.getValue().isSelected()) {
                        enabled.put(entry.getKey(), entry.getValue().isSelected());
                    }
                }
                values = PythonHintsSettings.edit(snapshot, enabled,
                        Objects.equals(initialSeverity, hints.severity()) ? null : hints.severity());
            }
            PythonEditorSettings.getDefault().apply(snapshot, PythonEditorSettings.text(values));
            changed = false; update(); changes.firePropertyChange(PROP_CHANGED, true, false);
        } catch (IOException | java.text.ParseException ex) {
            error.setText(ex.getMessage());
            org.openide.DialogDisplayer.getDefault().notify(new org.openide.NotifyDescriptor.Message(
                    Bundle.CTL_PythonSettingsApplyError(ex.getMessage()), org.openide.NotifyDescriptor.ERROR_MESSAGE));
        }
    }

    @Override public void cancel() { changed = false; snapshot = null; }
    @Override public boolean isValid() { return snapshot != null; }
    @Override public boolean isChanged() { return changed; }
    @Override public HelpCtx getHelpCtx() { return new HelpCtx(PythonEditorHelp.ID); }
    @Override public JComponent getComponent(Lookup lookup) { return panel(); }
    @Override public void addPropertyChangeListener(PropertyChangeListener listener) { changes.addPropertyChangeListener(listener); }
    @Override public void removePropertyChangeListener(PropertyChangeListener listener) { changes.removePropertyChangeListener(listener); }
}
