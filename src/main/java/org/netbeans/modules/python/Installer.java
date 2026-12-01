package org.netbeans.modules.python;

import java.io.IOException;
import java.nio.file.Files;
import kong.unirest.Unirest;
import org.openide.modules.ModuleInstall;
import org.openide.util.Exceptions;
import org.openide.util.NbBundle;
import org.openide.util.NbPreferences;
import org.openide.util.RequestProcessor;

@NbBundle.Messages("CTL_InstallError=Error while installing dependencies!")
public class Installer extends ModuleInstall {

    private static final long serialVersionUID = 1L;
    RequestProcessor requestProcessor = new RequestProcessor(this.getClass()
            .getName(), 1
    );

////TODO
    //clean testrunner
    //clean ressources
    //clean projectproperties
    @Override
    public void restored() {
        Unirest.config().cacheResponses(true);
        // Install the language server when it is missing; reinstall on every start only when the
        // user asks for it (Options, Python, Lsp Server), as that panel's own default is off.
        requestProcessor.post(() -> {
            if (NbPreferences.root().getBoolean("autoUpdate", false) || !PythonUtility.isServerInstalled()) {
                if (PythonUtility.installLsp(this.getClass().getClassLoader()) != 0) {
                    throw new PythonCustomException(Bundle.CTL_InstallError());
                }
            }
        });
        // This build is made and updated by its own recipe for NetBeans 32; the maker's update
        // center is not added, so the IDE never offers the maker's build in place of this one.
    }

    @Override
    public void close() {
        if (super.closing()) {
            try {
                Files.deleteIfExists(PythonUtility.PYLSP_VENV_DIR.toPath().resolve("lsp_log_file"));
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
        }
    }

}
