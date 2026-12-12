package org.netbeans.modules.python.options;

import java.awt.Component;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JList;
import org.openide.util.ImageUtilities;

/**
 *
 * @author albilu
 */
public class PythonPackagesListRenderer extends DefaultListCellRenderer {

    private static final long serialVersionUID = 1L;
    static final Icon ICON = ImageUtilities.image2Icon(ImageUtilities
            .loadImage("org/netbeans/modules/python/passed.png", false));
    static final Icon ICON_ERROR = ImageUtilities.image2Icon(ImageUtilities
            .loadImage("org/netbeans/modules/python/test-error_16.png", false));

    @org.openide.util.NbBundle.Messages({"CTL_PackageInstalled=Installed", "CTL_PackageMissing=Not Installed"})
    @Override
    public Component getListCellRendererComponent(JList<?> list, Object value, int index,
            boolean isSelected, boolean cellHasFocus) {

        JLabel label = (JLabel) super.getListCellRendererComponent(
                list, value, index, isSelected, cellHasFocus);
        PythonLspServerConfigsPanel.PackageRow row = (PythonLspServerConfigsPanel.PackageRow) value;
        label.setText(row.label);
        label.setIcon(null);
        label.setToolTipText(null);
        label.setFont(list.getFont());
        label.setHorizontalTextPosition(JLabel.LEFT);
        if (row.heading()) {
            label.setFont(list.getFont().deriveFont(java.awt.Font.BOLD));
        } else if (row.installed) {
            label.setToolTipText(Bundle.CTL_PackageInstalled());
            label.setIcon(ICON);
        } else {
            label.setToolTipText(Bundle.CTL_PackageMissing());
            label.setIcon(ICON_ERROR);

        }
        return label;
    }

}
