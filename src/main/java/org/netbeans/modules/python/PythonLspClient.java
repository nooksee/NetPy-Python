package org.netbeans.modules.python;

/**
 *
 */
import java.io.IOException;
import org.netbeans.api.editor.mimelookup.MimeRegistration;
import org.netbeans.modules.lsp.client.spi.LanguageServerProvider;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;

@MimeRegistration(mimeType = PythonUtility.PYTHON_MIME_TYPE,
        service = LanguageServerProvider.class, position = 600)
public class PythonLspClient implements LanguageServerProvider {

    @Override
    public LanguageServerDescription startServer(Lookup lkp) {
        try {
            Process p = new ProcessBuilder(
                    PythonUtility.getLspPythonExe(),
                    // isolated: no file in the IDE's working folder, which may be an opened project,
                    // can shadow a module the server imports
                    "-I",
                    "-m",
                    "pylsp",
                    "--verbose",
                    "--log-file",
                    PythonUtility.LSP_LOG.toString()
            //,
            //"-v"
            )
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start();
            return LanguageServerDescription.create(p.getInputStream(),
                    p.getOutputStream(), p
            );
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
            return null;
        }
    }

}
