package org.netbeans.modules.python.projectproperties;

/**
 *
 * @author albilu
 */
import java.awt.Dialog;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.ui.ProjectProblems;
import org.netbeans.modules.python.project.PythonProject;
import org.netbeans.modules.python.project.PythonProjectProblemProvider;
import org.netbeans.modules.python.PythonPropertiesNotifier;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.spi.project.ui.CustomizerProvider;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.util.Exceptions;
import org.openide.util.lookup.Lookups;

public class PythonCustomizerProvider implements CustomizerProvider {

    public final PythonProject project;

    public static final String CUSTOMIZER_FOLDER_PATH
            = "Projects/org-netbeans-modules-python/Customizer";

    public PythonCustomizerProvider(PythonProject project) {
        this.project = project;
    }

    @Override
    public void showCustomizer() {
        DialogEdits edits = new DialogEdits();
        Dialog dialog = ProjectCustomizer.createCustomizerDialog(
                //Path to layer folder:
                CUSTOMIZER_FOLDER_PATH,
                //Lookup, which must contain, at least, the Project:
                Lookups.fixed(project, edits),
                //Preselected category:
                "General",
                //OK button listener:
                new OKOptionListener(edits),
                //HelpCtx for Help button of dialog:
                null);
        dialog.setTitle("Project Properties - " + ProjectUtils
                .getInformation(project).getDisplayName());
        dialog.setVisible(true);
    }

    private class OKOptionListener implements ActionListener {

        private final DialogEdits edits;

        OKOptionListener(DialogEdits edits) {
            this.edits = edits;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            try {
                if (edits.save(project) && ProjectProblems.isBroken(project)) {
                    ProjectProblems.showAlert(project);
                }
                PythonPropertiesNotifier.firePropertiesChange();
                fireProblemsChange(project);
                ProjectManager.getDefault().saveProject(project);
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
        }

    }

    /** Pages and pending changes belong to this dialog, never to the project globally. */
    static final class DialogEdits {

        private final List<Supplier<Map<String, String>>> pages = new ArrayList<>();
        private BooleanSupplier generalChanged = () -> false;
        private Runnable saveGeneral = () -> {};

        void general(BooleanSupplier changed, Runnable save) {
            generalChanged = changed;
            saveGeneral = save;
        }

        void addPage(Supplier<Map<String, String>> changes) {
            pages.add(changes);
        }

        Map<String, String> changes() {
            Map<String, String> changes = new LinkedHashMap<>();
            pages.forEach(page -> changes.putAll(page.get()));
            return changes;
        }

        boolean save(PythonProject project) throws IOException {
            Map<String, String> changes = changes();
            if (changes.isEmpty() && !generalChanged.getAsBoolean()) {
                return false;
            }
            // Keep General's existing interpreter write alongside confirmed edits.
            saveGeneral.run();
            PythonUtility.updateProjectProperties(project, changes);
            return true;
        }
    }

    private static void fireProblemsChange(org.netbeans.api.project.Project project) {
        PythonProjectProblemProvider provider = project.getLookup().lookup(PythonProjectProblemProvider.class);
        if (provider != null) {
            provider.fireProblemsChange();
        }
    }
}
