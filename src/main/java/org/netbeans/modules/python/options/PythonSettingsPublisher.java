package org.netbeans.modules.python.options;

import java.util.Collection;
import java.util.List;
import org.eclipse.lsp4j.DidChangeConfigurationParams;
import org.netbeans.modules.lsp.client.LSPBindings;
import org.netbeans.modules.python.PythonLspSettings;
import org.netbeans.modules.python.PythonUtility;
import org.openide.util.Exceptions;
import org.openide.util.RequestProcessor;

/** Applied JSON is independent of project startup and interpreter selection. */
final class PythonSettingsPublisher {
    private static final RequestProcessor RP = new RequestProcessor(PythonSettingsPublisher.class.getName(), 1);

    private PythonSettingsPublisher() { }

    static void publish(String json) {
        RP.post(() -> send(json, LSPBindings.getAllBindings()));
    }

    static int send(String json, Collection<LSPBindings> bindings) {
        DidChangeConfigurationParams params = new DidChangeConfigurationParams(PythonLspSettings.payload(json));
        int sent = 0;
        for (LSPBindings binding : bindings) {
            // Existing bindings expose their opened files, but not a public MIME
            // inventory. Do not start a server or guess an idle server's language.
            if (List.copyOf(binding.getOpenedFiles()).stream().noneMatch(file ->
                    PythonUtility.PYTHON_MIME_TYPE.equals(file.getMIMEType()))) {
                continue;
            }
            try {
                binding.getWorkspaceService().didChangeConfiguration(params);
                sent++;
            } catch (RuntimeException ex) {
                Exceptions.printStackTrace(ex);
            }
        }
        return sent;
    }
}
