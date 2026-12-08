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
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.filesystems.FileUtil;
import org.openide.util.Exceptions;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbBundle.Messages;

@Messages({
    "CTL_PythonFormatting=Python formatter", "CTL_PythonHints=Python language server hints",
    "CTL_PythonFormatter=Formatter", "CTL_PythonLineLength=Line length",
    "CTL_PythonIndent=Indent size (pycodestyle checks)", "CTL_PythonSort=Sort imports on Format",
    "CTL_PythonNone=None", "CTL_PythonCustom=Custom / legacy (use Configs)",
    "CTL_PythonFormattingNote=<html>Ruff selection enables its shared lint/format plugin. Black keeps Ruff lint unchanged.<br>Ruff and Black use four spaces unless their project configuration overrides it.<br>Project configuration may override these server defaults. Custom settings remain in Configs.</html>",
    "CTL_PythonHintsNote=<html>Ruff uses one enable switch for linting and formatting; disabling it also stops Ruff formatting.<br>Mypy, Pylint and duplicate linters can slow editing. Enable only the checks you need.<br>Installed server plugins are required. Existing project configuration keeps its precedence.</html>",
    "CTL_PythonReloadNote=<html>Apply sends changed settings to servers with open Python files.<br>After startup or restart, unchanged Apply sends nothing.<br>Reopening a project sends saved settings. Standalone files need an explicit setting change.<br>Black configuration caching may also require a server restart.</html>",
    "CTL_PythonPreview=Python example (format the editor to see the selected server's output)",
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
    private JSpinner line, indent;
    private JCheckBox sort;
    private JLabel error;
    private PythonEditorSettings.Snapshot snapshot;
    private String initialFormatter;
    private int initialLine, initialIndent;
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
            indent = new JSpinner(new SpinnerNumberModel(4, 1, 16, 1)); indent.setName("python-indent-size");
            sort = new JCheckBox(Bundle.CTL_PythonSort()); sort.setName("python-sort-imports");
            controls.add(new JLabel(Bundle.CTL_PythonFormatter())); controls.add(formatter);
            controls.add(new JLabel(Bundle.CTL_PythonLineLength())); controls.add(line);
            controls.add(new JLabel(Bundle.CTL_PythonIndent())); controls.add(indent);
            controls.add(sort); controls.add(new JLabel());
            formatter.addActionListener(event -> {
                if (!loading && snapshot != null) {
                    loading = true;
                    line.setValue(PythonFormattingSettings.lineLength(PythonFormattingSettings.effective(snapshot), selectedFormatter()));
                    loading = false;
                }
                updateEnabled(); edited();
            });
            line.addChangeListener(event -> edited()); indent.addChangeListener(event -> edited());
            sort.addActionListener(event -> edited());
        } else {
            for (String name : new String[]{"ruff", "pyflakes", "pycodestyle", "mccabe", "flake8", "pydocstyle", "pylint", "pylsp_mypy"}) {
                JCheckBox checkbox = new JCheckBox("pylsp_mypy".equals(name) ? "Mypy" : name);
                checkbox.setName("python-hint-" + name); checkbox.addActionListener(event -> edited());
                linters.put(name, checkbox); controls.add(checkbox);
            }
        }
        JPanel north = new JPanel(new BorderLayout(8, 8));
        north.add(controls, BorderLayout.NORTH);
        north.add(new JLabel(formatting ? Bundle.CTL_PythonFormattingNote() : Bundle.CTL_PythonHintsNote()), BorderLayout.CENTER);
        north.add(new JLabel(Bundle.CTL_PythonReloadNote()), BorderLayout.SOUTH);
        panel.add(north, BorderLayout.NORTH);
        if (formatting) {
            JEditorPane preview = new JEditorPane(); preview.setEditable(false); preview.setContentType("text/x-python");
            preview.setName("python-format-preview");
            var example = FileUtil.getConfigFile("OptionsDialog/PreviewExamples/text/x-python");
            if (example != null) {
                try { preview.setText(example.asText()); } catch (IOException ex) { Exceptions.printStackTrace(ex); }
            }
            JScrollPane scroll = new JScrollPane(preview);
            scroll.setBorder(BorderFactory.createTitledBorder(Bundle.CTL_PythonPreview())); panel.add(scroll, BorderLayout.CENTER);
        }
        error = new JLabel(" "); error.setForeground(Color.RED); error.setName("python-settings-error");
        panel.add(error, BorderLayout.SOUTH);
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
                initialIndent = effective.path("plugins").path("pycodestyle").path("indentSize").asInt(4); indent.setValue(initialIndent);
                initialSort = PythonFormattingSettings.sort(effective, initialFormatter); sort.setSelected(initialSort);
                updateEnabled();
            } else {
                linters.forEach((name, box) -> {
                    boolean enabled = PythonFormattingSettings.enabled(effective, name,
                            "pylsp_mypy".equals(name));
                    box.setSelected(enabled); initialLinters.put(name, enabled);
                });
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
                || initialLine != ((Number) line.getValue()).intValue() || initialIndent != ((Number) indent.getValue()).intValue()
                || initialSort != sort.isSelected() : linters.entrySet().stream().anyMatch(entry ->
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
                line.commitEdit(); indent.commitEdit();
                String active = selectedFormatter();
                boolean selected = !Objects.equals(initialFormatter, active);
                values = PythonFormattingSettings.edit(snapshot, selected ? active : null,
                        selected || initialLine != ((Number) line.getValue()).intValue() ? ((Number) line.getValue()).intValue() : null,
                        initialIndent != ((Number) indent.getValue()).intValue() ? ((Number) indent.getValue()).intValue() : null,
                        selected || initialSort != sort.isSelected() ? sort.isSelected() : null);
            } else {
                values = snapshot.values();
                for (var entry : linters.entrySet()) {
                    if (initialLinters.get(entry.getKey()) != entry.getValue().isSelected()) {
                        // A first explicit Ruff choice retains the legacy format=false
                        // boundary unless the formatter page opts in separately.
                        if ("ruff".equals(entry.getKey()) && !values.path("plugins").has("ruff")) {
                            PythonEditorSettings.set(values, false, "plugins", "ruff", "formatEnabled");
                        }
                        PythonEditorSettings.set(values, entry.getValue().isSelected(), "plugins", entry.getKey(), "enabled");
                    }
                }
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
    @Override public HelpCtx getHelpCtx() { return HelpCtx.DEFAULT_HELP; }
    @Override public JComponent getComponent(Lookup lookup) { return panel(); }
    @Override public void addPropertyChangeListener(PropertyChangeListener listener) { changes.addPropertyChangeListener(listener); }
    @Override public void removePropertyChangeListener(PropertyChangeListener listener) { changes.removePropertyChangeListener(listener); }
}
