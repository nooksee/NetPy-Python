package org.netbeans.modules.python.options;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreePath;
import org.openide.util.NbBundle.Messages;

@Messages({
    "CTL_PythonChecks=Python checks", "CTL_PythonLinters=Linters", "CTL_PythonTypes=Type checking",
    "CTL_PythonDescription=Description", "CTL_PythonHintEnabled=Enabled", "CTL_PythonShowAs=Show As:",
    "CTL_PythonSeverityDefault=Tool default", "CTL_PythonSeverityError=Error",
    "CTL_PythonSeverityWarning=Warning", "CTL_PythonSeverityInformation=Information",
    "CTL_PythonSeverityHint=Hint", "CTL_PythonSeverityCustom=Custom (use Configs)",
    "CTL_PythonNativeSeverity=This tool determines diagnostic severity; Configs retains its supported settings.",
    "CTL_PythonRuffSeverity=Default severity for Ruff diagnostics. More-specific rule prefixes in Configs take precedence.",
    "DESC_PythonRuff=Fast lint checks. Ruff shares its enable switch with the Ruff formatter.",
    "DESC_PythonPyflakes=Checks undefined names and unused imports. Severity is determined by the diagnostic.",
    "DESC_PythonPycodestyle=Checks style conventions. Indentation checks are configured in Configs; editor indentation is in Formatting > Tabs And Indents.",
    "DESC_PythonMccabe=Checks code complexity against the configured threshold.",
    "DESC_PythonFlake8=Combines style, name and complexity checks. Severity follows its diagnostic codes.",
    "DESC_PythonPydocstyle=Checks docstring conventions.",
    "DESC_PythonPylint=Checks code quality. Severity follows Pylint message categories.",
    "DESC_PythonMypy=Checks types. Errors and notes retain Mypy severity. Live checks can slow editing."
})
final class PythonHintsPanel extends JPanel {
    private static final String[] NAMES = {"Ruff", "Pyflakes", "pycodestyle", "mccabe", "Flake8", "pydocstyle", "Pylint", "Mypy"};
    private final Map<String, JCheckBox> choices;
    private final JTree tree;
    private final JTextArea description = new JTextArea();
    private final JCheckBox enabled = new JCheckBox(Bundle.CTL_PythonHintEnabled());
    private final JComboBox<String> showAs = new JComboBox<>(new String[]{Bundle.CTL_PythonSeverityDefault(),
        Bundle.CTL_PythonSeverityError(), Bundle.CTL_PythonSeverityWarning(), Bundle.CTL_PythonSeverityInformation(),
        Bundle.CTL_PythonSeverityHint(), Bundle.CTL_PythonSeverityCustom()});
    private final Runnable edited;
    private boolean loading;
    private String severity = "default";

    PythonHintsPanel(Map<String, JCheckBox> choices, Runnable edited) {
        super(new BorderLayout(8, 8));
        this.choices = choices;
        this.edited = edited;
        var root = new DefaultMutableTreeNode(Bundle.CTL_PythonChecks());
        var lint = new DefaultMutableTreeNode(Bundle.CTL_PythonLinters());
        var types = new DefaultMutableTreeNode(Bundle.CTL_PythonTypes());
        root.add(lint); root.add(types);
        for (String tool : PythonHintsSettings.TOOLS) {
            ("pylsp_mypy".equals(tool) ? types : lint).add(new DefaultMutableTreeNode(tool));
        }
        tree = new JTree(root); tree.setName("python-hints-tree"); tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getAccessibleContext().setAccessibleName(Bundle.CTL_PythonChecks());
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree view, Object value, boolean selected,
                    boolean expanded, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(view, value, selected, expanded, leaf, row, focus);
                String tool = tool(value);
                if (tool == null) { return this; }
                JCheckBox box = new JCheckBox(NAMES[PythonHintsSettings.TOOLS.indexOf(tool)], choices.get(tool).isSelected());
                box.setFont(view.getFont()); box.setOpaque(true);
                box.setBackground(selected ? getBackgroundSelectionColor() : getBackgroundNonSelectionColor());
                box.setForeground(selected ? getTextSelectionColor() : getTextNonSelectionColor());
                return box;
            }
        });
        tree.addTreeSelectionListener(event -> refresh());
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) {
                TreePath path = tree.getPathForLocation(event.getX(), event.getY());
                if (path != null && event.getX() < tree.getPathBounds(path).x + 22) {
                    tree.setSelectionPath(path); toggle();
                }
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "toggle-python-hint");
        tree.getActionMap().put("toggle-python-hint", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { toggle(); }
        });
        JPanel details = new JPanel(new BorderLayout(8, 8));
        description.setName("python-hint-description"); description.setEditable(false);
        description.setLineWrap(true); description.setWrapStyleWord(true); description.setRows(5);
        description.setFont(new JLabel().getFont()); description.setBackground(details.getBackground());
        JScrollPane descriptionPane = new JScrollPane(description);
        descriptionPane.setBorder(BorderFactory.createTitledBorder(Bundle.CTL_PythonDescription()));
        details.add(descriptionPane, BorderLayout.CENTER);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        enabled.setName("python-hint-enabled"); showAs.setName("python-hint-severity");
        JLabel severityLabel = new JLabel(Bundle.CTL_PythonShowAs()); severityLabel.setLabelFor(showAs);
        controls.add(enabled); controls.add(severityLabel); controls.add(showAs);
        details.add(controls, BorderLayout.NORTH);
        enabled.addActionListener(event -> { if (!loading) { toggle(); } });
        showAs.addActionListener(event -> {
            if (!loading && "ruff".equals(selectedTool())) {
                severity = PythonHintsSettings.SEVERITIES.get(showAs.getSelectedIndex()); edited.run();
            }
        });
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree), details);
        split.setResizeWeight(.4); split.setDividerLocation(220); split.setBorder(null); add(split);
        for (int row = 0; row < tree.getRowCount(); row++) { tree.expandRow(row); }
        tree.setSelectionRow(1);
    }

    private String tool(Object value) {
        Object name = ((DefaultMutableTreeNode) value).getUserObject();
        return choices.containsKey(name) ? name.toString() : null;
    }

    private String selectedTool() {
        return tree.getSelectionPath() == null ? null : tool(tree.getSelectionPath().getLastPathComponent());
    }

    private void toggle() {
        String tool = selectedTool();
        if (tool != null) { choices.get(tool).doClick(); refresh(); tree.repaint(); }
    }

    String severity() { return severity; }
    void loadSeverity(String value) {
        loading = true;
        try {
            if ("custom".equals(value) && showAs.getItemCount() == 5) {
                showAs.addItem(Bundle.CTL_PythonSeverityCustom());
            } else if (!"custom".equals(value) && showAs.getItemCount() == 6) {
                showAs.removeItemAt(5);
            }
            severity = value;
        } finally { loading = false; }
        refresh(); tree.repaint();
    }

    private void refresh() {
        loading = true;
        try {
            String tool = selectedTool();
            enabled.setEnabled(tool != null); enabled.setSelected(tool != null && choices.get(tool).isSelected());
            showAs.setEnabled("ruff".equals(tool));
            showAs.setSelectedIndex("ruff".equals(tool) ? PythonHintsSettings.SEVERITIES.indexOf(severity) : 0);
            showAs.setToolTipText("ruff".equals(tool) ? Bundle.CTL_PythonRuffSeverity() : Bundle.CTL_PythonNativeSeverity());
            description.setText(tool == null ? "" : switch (tool) {
                case "ruff" -> Bundle.DESC_PythonRuff();
                case "pyflakes" -> Bundle.DESC_PythonPyflakes();
                case "pycodestyle" -> Bundle.DESC_PythonPycodestyle();
                case "mccabe" -> Bundle.DESC_PythonMccabe();
                case "flake8" -> Bundle.DESC_PythonFlake8();
                case "pydocstyle" -> Bundle.DESC_PythonPydocstyle();
                case "pylint" -> Bundle.DESC_PythonPylint();
                default -> Bundle.DESC_PythonMypy();
            });
            description.setCaretPosition(0);
        } finally { loading = false; }
    }
}
