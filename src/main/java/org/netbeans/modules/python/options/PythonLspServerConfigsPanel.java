package org.netbeans.modules.python.options;

import java.awt.event.ActionEvent;
import java.io.IOException;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.netbeans.modules.python.PythonUtility;
import org.openide.util.Exceptions;
import org.openide.util.NbPreferences;
import org.openide.util.RequestProcessor;
import org.openide.util.NbBundle;

@NbBundle.Messages({
    "CTL_PythonAutoCompletion=Show completion automatically",
    "DESC_PythonAutoCompletion=Show Python code template suggestions while typing."
})
final class PythonLspServerConfigsPanel extends javax.swing.JPanel {

    private static final long serialVersionUID = 1L;

    RequestProcessor RP = new RequestProcessor(this.getClass().getName(), 1);

    public static String[] PACKAGES = {
        "pylsp",
        "python-lsp-isort",
        "python-lsp-ruff",
        "pylsp-mypy",
        "pylsp-rope",
        "black",
        "python-lsp-black",
        "isort",
        "pyls-memestra",
        "ptpython",
        "ipython",
        "pytest",
        "build",
        "pdoc",
        "poetry"
    };

    static final class PackageRow {
        final String distribution;
        final String label;
        final boolean installed;
        PackageRow(String distribution, String label, boolean installed) {
            this.distribution = distribution; this.label = label; this.installed = installed;
        }
        boolean heading() { return distribution == null; }
        @Override public String toString() { return label; }
    }

    static String normalizePackage(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).replaceAll("[-_.]+", "-");
    }

    @NbBundle.Messages({
        "CTL_LspPackages=Language Server and Plugins", "CTL_PythonTools=Tools",
        "CTL_PackageInstall=Install", "CTL_PackageUpdate=Update", "CTL_PackageOperation={0} {1}",
        "CTL_PythonLspServer=python-lsp-server", "CTL_LspIsort=python-lsp-isort",
        "CTL_LspRuff=Ruff (python-lsp-ruff)", "CTL_LspMypy=Mypy (pylsp-mypy)",
        "CTL_LspRope=Rope (pylsp-rope)", "CTL_Black=Black", "CTL_LspBlack=python-lsp-black",
        "CTL_Isort=isort", "CTL_Memestra=Memestra", "CTL_Ptpython=ptpython", "CTL_IPython=IPython",
        "CTL_Pytest=pytest", "CTL_Build=build", "CTL_Pdoc=pdoc", "CTL_Poetry=Poetry"
    })
    static String packageLabel(String id) {
        return switch (id) {
            case "pylsp" -> Bundle.CTL_PythonLspServer();
            case "python-lsp-isort" -> Bundle.CTL_LspIsort();
            case "python-lsp-ruff" -> Bundle.CTL_LspRuff();
            case "pylsp-mypy" -> Bundle.CTL_LspMypy();
            case "pylsp-rope" -> Bundle.CTL_LspRope();
            case "black" -> Bundle.CTL_Black();
            case "python-lsp-black" -> Bundle.CTL_LspBlack();
            case "isort" -> Bundle.CTL_Isort();
            case "pyls-memestra" -> Bundle.CTL_Memestra();
            case "ptpython" -> Bundle.CTL_Ptpython();
            case "ipython" -> Bundle.CTL_IPython();
            case "pytest" -> Bundle.CTL_Pytest();
            case "build" -> Bundle.CTL_Build();
            case "pdoc" -> Bundle.CTL_Pdoc();
            case "poetry" -> Bundle.CTL_Poetry();
            default -> throw new IllegalArgumentException(id);
        };
    }

    static DefaultListModel<PackageRow> packageRows(String pipListOutput) {
        java.util.Set<String> installed = new java.util.HashSet<>();
        pipListOutput.lines().forEach(line -> {
            String[] columns = line.trim().split("\\s+");
            if (columns.length >= 2 && columns[0].matches("[A-Za-z0-9][A-Za-z0-9._-]*")
                    && columns[1].matches("[0-9].*")) { installed.add(normalizePackage(columns[0])); }
        });
        DefaultListModel<PackageRow> model = new DefaultListModel<>();
        model.addElement(new PackageRow(null, Bundle.CTL_LspPackages(), false));
        for (String id : PACKAGES) {
            if (id.equals("ptpython")) { model.addElement(new PackageRow(null, Bundle.CTL_PythonTools(), false)); }
            String distribution = id.equals("pylsp") ? "python-lsp-server" : id;
            model.addElement(new PackageRow(distribution, packageLabel(id), installed.contains(normalizePackage(distribution))));
        }
        return model;
    }

    static String[] packageCommand(String python, PackageRow row) {
        if (row == null || row.heading()) { return null; }
        return new String[]{python, "-m", "pip", "install", "--upgrade", row.distribution};
    }

    private final PythonLspServerConfigsOptionsPanelController controller;
    private final JCheckBox completionCheckBox = new JCheckBox(Bundle.CTL_PythonAutoCompletion());
    private PythonEditorSettings.ConfigsDraft draft;
    private boolean loading;

    PythonLspServerConfigsPanel(PythonLspServerConfigsOptionsPanelController controller) {
        this.controller = controller;
        initComponents();
        completionCheckBox.setToolTipText(Bundle.DESC_PythonAutoCompletion());
        completionCheckBox.addActionListener(e -> { if (!loading) { controller.changed(); } });
        add(completionCheckBox, java.awt.BorderLayout.NORTH);
        lspList.setCellRenderer(new PythonPackagesListRenderer());
        //  listen to changes in form fields and call controller.changed()
        DocumentListener dl = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                if (!loading) { controller.changed(); }
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                if (!loading) { controller.changed(); }
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                if (!loading) { controller.changed(); }
            }
        };
        lspEditorPane.getDocument().addDocumentListener(dl);
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        lspSplitPane = new javax.swing.JSplitPane();
        lspPanel = new javax.swing.JPanel();
        lspServerCheckBox = new javax.swing.JCheckBox();
        lspServerLabel = new javax.swing.JLabel();
        lspScrollPane = new javax.swing.JScrollPane();
        lspList = new javax.swing.JList();
        lspPythonVersionLabel = new javax.swing.JLabel();
        lspSettingsPanel = new javax.swing.JPanel();
        lspSettingsScrollPane = new javax.swing.JScrollPane();
        lspEditorPane = new javax.swing.JEditorPane();
        errroLabel = new javax.swing.JLabel();

        setLayout(new java.awt.BorderLayout());

        lspSplitPane.setDividerSize(1);
        lspSplitPane.setEnabled(false);

        org.openide.awt.Mnemonics.setLocalizedText(lspServerCheckBox, org.openide.util.NbBundle.getMessage(PythonLspServerConfigsPanel.class, "PythonLspServerConfigsPanel.lspServerCheckBox.text")); // NOI18N
        lspServerCheckBox.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent evt) {
                lspServerCheckBoxStateChanged(evt);
            }
        });

        lspServerLabel.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(lspServerLabel, org.openide.util.NbBundle.getMessage(PythonLspServerConfigsPanel.class, "PythonLspServerConfigsPanel.lspServerLabel.text")); // NOI18N

        lspList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        lspList.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                lspListMouseClicked(evt);
            }
        });
        lspScrollPane.setViewportView(lspList);

        lspPythonVersionLabel.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(lspPythonVersionLabel, org.openide.util.NbBundle.getMessage(PythonLspServerConfigsPanel.class, "PythonLspServerConfigsPanel.lspPythonVersionLabel.text")); // NOI18N

        javax.swing.GroupLayout lspPanelLayout = new javax.swing.GroupLayout(lspPanel);
        lspPanel.setLayout(lspPanelLayout);
        lspPanelLayout.setHorizontalGroup(
            lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(lspPanelLayout.createSequentialGroup()
                .addContainerGap()
                .addGroup(lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(lspPythonVersionLabel, javax.swing.GroupLayout.DEFAULT_SIZE, 245, Short.MAX_VALUE)
                    .addComponent(lspServerLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                .addContainerGap())
            .addGroup(lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(lspPanelLayout.createSequentialGroup()
                    .addContainerGap()
                    .addGroup(lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addComponent(lspServerCheckBox)
                        .addComponent(lspScrollPane, javax.swing.GroupLayout.PREFERRED_SIZE, 0, Short.MAX_VALUE))
                    .addContainerGap()))
        );
        lspPanelLayout.setVerticalGroup(
            lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(lspPanelLayout.createSequentialGroup()
                .addGap(34, 34, 34)
                .addComponent(lspPythonVersionLabel, javax.swing.GroupLayout.PREFERRED_SIZE, 18, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(lspServerLabel, javax.swing.GroupLayout.PREFERRED_SIZE, 18, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addContainerGap())
            .addGroup(lspPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(lspPanelLayout.createSequentialGroup()
                    .addContainerGap()
                    .addComponent(lspServerCheckBox)
                    .addGap(56, 56, 56)
                    .addComponent(lspScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 309, Short.MAX_VALUE)
                    .addGap(30, 30, 30)))
        );

        lspSplitPane.setLeftComponent(lspPanel);

        lspSettingsScrollPane.setBorder(javax.swing.BorderFactory.createTitledBorder(org.openide.util.NbBundle.getMessage(PythonLspServerConfigsPanel.class, "PythonLspServerConfigsPanel.lspSettingsScrollPane.border.title"))); // NOI18N
        lspSettingsScrollPane.setPreferredSize(new java.awt.Dimension(10, 942));
        lspSettingsScrollPane.setRowHeaderView(null);
        lspSettingsScrollPane.setViewportView(null);

        lspEditorPane.setContentType("text/x-json"); // NOI18N
        lspSettingsScrollPane.setViewportView(lspEditorPane);

        errroLabel.setForeground(new java.awt.Color(255, 0, 0));
        org.openide.awt.Mnemonics.setLocalizedText(errroLabel, org.openide.util.NbBundle.getMessage(PythonLspServerConfigsPanel.class, "PythonLspServerConfigsPanel.errroLabel.text")); // NOI18N

        javax.swing.GroupLayout lspSettingsPanelLayout = new javax.swing.GroupLayout(lspSettingsPanel);
        lspSettingsPanel.setLayout(lspSettingsPanelLayout);
        lspSettingsPanelLayout.setHorizontalGroup(
            lspSettingsPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(lspSettingsPanelLayout.createSequentialGroup()
                .addContainerGap()
                .addComponent(errroLabel, javax.swing.GroupLayout.DEFAULT_SIZE, 357, Short.MAX_VALUE)
                .addContainerGap())
            .addGroup(lspSettingsPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(lspSettingsPanelLayout.createSequentialGroup()
                    .addContainerGap()
                    .addComponent(lspSettingsScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 357, Short.MAX_VALUE)
                    .addContainerGap()))
        );
        lspSettingsPanelLayout.setVerticalGroup(
            lspSettingsPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, lspSettingsPanelLayout.createSequentialGroup()
                .addContainerGap(418, Short.MAX_VALUE)
                .addComponent(errroLabel)
                .addContainerGap())
            .addGroup(lspSettingsPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(lspSettingsPanelLayout.createSequentialGroup()
                    .addContainerGap()
                    .addComponent(lspSettingsScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 390, Short.MAX_VALUE)
                    .addGap(28, 28, 28)))
        );

        lspSplitPane.setRightComponent(lspSettingsPanel);

        add(lspSplitPane, java.awt.BorderLayout.CENTER);
    }// </editor-fold>//GEN-END:initComponents

    private void lspServerCheckBoxStateChanged(javax.swing.event.ChangeEvent evt) {//GEN-FIRST:event_lspServerCheckBoxStateChanged
        if (!loading) { controller.changed(); }
    }//GEN-LAST:event_lspServerCheckBoxStateChanged

    private void lspListMouseClicked(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_lspListMouseClicked
        if (!SwingUtilities.isRightMouseButton(evt)) { return; }
        JPopupMenu menu = packageMenuAt(evt.getPoint());
        if (menu != null) { menu.show(evt.getComponent(), evt.getX(), evt.getY()); }
    }//GEN-LAST:event_lspListMouseClicked

    JPopupMenu packageMenuAt(java.awt.Point point) {
        int index = lspList.locationToIndex(point);
        if (index < 0 || !lspList.getCellBounds(index, index).contains(point)) { return null; }
        Object value = lspList.getModel().getElementAt(index);
        if (!(value instanceof PackageRow) || ((PackageRow) value).heading()) { return null; }
        PackageRow row = (PackageRow) value;
        lspList.setSelectedIndex(index);
        String action = row.installed ? Bundle.CTL_PackageUpdate() : Bundle.CTL_PackageInstall();
        JMenuItem item = new JMenuItem(action);
        item.addActionListener((ActionEvent event) -> PythonUtility.processExecutor(
                packageCommand(PythonUtility.getLspPythonExe(), row), Bundle.CTL_PackageOperation(action, row.distribution)));
        JPopupMenu menu = new JPopupMenu();
        menu.add(item);
        return menu;
    }

    void load() {
        loading = true;
        try {
            showDraft(PythonEditorSettings.getDefault().readRaw());
            lspServerCheckBox.setSelected(NbPreferences.root().getBoolean("autoUpdate", false));
            errroLabel.setText(" ");
            valid(); // Show validation feedback without hiding damaged raw text.
        } catch (IOException ex) {
            draft = null;
            completionCheckBox.setEnabled(false);
            errroLabel.setText(ex.getMessage());
        } finally {
            loading = false;
        }
        // Package discovery must never replace staged editor text when it completes.
        RP.post(() -> {
            try {
                String server = PythonUtility.getServerVersion();
                String python = PythonUtility.getVersion(PythonUtility.getLspPythonExe());
                String pipListOutput = PythonUtility.getPipList(PythonUtility.getLspPythonExe());
                DefaultListModel<PackageRow> model = packageRows(pipListOutput);
                SwingUtilities.invokeLater(() -> {
                    lspServerLabel.setText(String.format("%s%s", "Current Version: ", server));
                    lspPythonVersionLabel.setText(String.format("%s%s", "Python Version: ", python));
                    lspList.setModel(model);
                });
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
        });
    }

    private void showDraft(PythonEditorSettings.RawSnapshot raw) {
        draft = PythonEditorSettings.configsDraft(raw);
        completionCheckBox.setEnabled(draft.editable());
        completionCheckBox.setSelected(draft.completionSelected());
        lspEditorPane.setText(draft.editorText());
    }

    boolean store() {
        if (!controller.isChanged()) { return true; }
        if (draft == null) { return false; }
        try {
            String edited = draft.textToSave(lspEditorPane.getText(), completionCheckBox.isSelected());
            if (!edited.equals(draft.raw().text())) {
                var saved = PythonEditorSettings.getDefault().applyRaw(draft.raw(), edited);
                loading = true;
                try { showDraft(saved); } finally { loading = false; }
            }
            NbPreferences.root().putBoolean("autoUpdate", lspServerCheckBox.isSelected());
            errroLabel.setText(" ");
            return true;
        } catch (IOException ex) {
            errroLabel.setText(ex.getMessage());
            return false;
        }
    }

    boolean valid() {
        if (draft == null) { return false; }
        try {
            PythonEditorSettings.parse(draft.textToSave(lspEditorPane.getText(), completionCheckBox.isSelected()));
            errroLabel.setText(" ");
            return true;
        } catch (IOException ex) {
            errroLabel.setText(ex.getMessage());
            return false;
        }
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JLabel errroLabel;
    private javax.swing.JEditorPane lspEditorPane;
    private javax.swing.JList lspList;
    private javax.swing.JPanel lspPanel;
    private javax.swing.JLabel lspPythonVersionLabel;
    private javax.swing.JScrollPane lspScrollPane;
    private javax.swing.JCheckBox lspServerCheckBox;
    private javax.swing.JLabel lspServerLabel;
    private javax.swing.JPanel lspSettingsPanel;
    private javax.swing.JScrollPane lspSettingsScrollPane;
    private javax.swing.JSplitPane lspSplitPane;
    // End of variables declaration//GEN-END:variables

}
