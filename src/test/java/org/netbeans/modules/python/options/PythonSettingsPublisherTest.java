package org.netbeans.modules.python.options;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.eclipse.lsp4j.DidChangeConfigurationParams;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.InitializeResult;
import org.eclipse.lsp4j.services.LanguageServer;
import org.eclipse.lsp4j.services.TextDocumentService;
import org.eclipse.lsp4j.services.WorkspaceService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.lsp.client.LSPBindings;
import org.openide.filesystems.FileUtil;
import static org.junit.Assert.*;

public class PythonSettingsPublisherTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private LSPBindings binding(List<DidChangeConfigurationParams> received, String extension) throws Exception {
        LanguageServer server = new LanguageServer() {
            @Override public CompletableFuture<InitializeResult> initialize(InitializeParams params) { return CompletableFuture.completedFuture(new InitializeResult()); }
            @Override public CompletableFuture<Object> shutdown() { return CompletableFuture.completedFuture(null); }
            @Override public void exit() { }
            @Override public TextDocumentService getTextDocumentService() { return new TextDocumentService() {
                @Override public void didOpen(org.eclipse.lsp4j.DidOpenTextDocumentParams params) { }
                @Override public void didChange(org.eclipse.lsp4j.DidChangeTextDocumentParams params) { }
                @Override public void didClose(org.eclipse.lsp4j.DidCloseTextDocumentParams params) { }
                @Override public void didSave(org.eclipse.lsp4j.DidSaveTextDocumentParams params) { }
            }; }
            @Override public WorkspaceService getWorkspaceService() { return new WorkspaceService() {
                @Override public void didChangeConfiguration(DidChangeConfigurationParams params) { received.add(params); }
                @Override public void didChangeWatchedFiles(org.eclipse.lsp4j.DidChangeWatchedFilesParams params) { }
            }; }
        };
        // Fixture only: construct bindings without starting or registering any server.
        var constructor = LSPBindings.class.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        LSPBindings binding = (LSPBindings) constructor.newInstance(server, new InitializeResult(), null, null);
        if (extension != null) {
            var file = tmp.newFile("example-" + java.util.UUID.randomUUID() + "." + extension);
            Files.writeString(file.toPath(), "synthetic");
            FileUtil.setMIMEType(extension, "py".equals(extension) ? "text/x-python" : "text/plain");
            binding.getOpenedFiles().add(FileUtil.toFileObject(file));
        }
        return binding;
    }

    @Test public void onlyExistingBindingsWithOpenPythonFilesReceiveTheAppliedPayload() throws Exception {
        List<DidChangeConfigurationParams> python = new ArrayList<>(), other = new ArrayList<>(), idle = new ArrayList<>();
        String json = "{\"auto_pop_completion\":true,\"plugins\":{\"jedi\":{\"environment\":\"/synthetic/project/.venv\"},\"unknown\":{\"value\":23}}}";
        assertEquals(1, PythonSettingsPublisher.send(json, List.of(binding(python, "py"), binding(other, "txt"), binding(idle, null))));
        assertTrue(other.isEmpty()); assertTrue(idle.isEmpty()); assertEquals(1, python.size());
        Map<?, ?> pylsp = (Map<?, ?>) ((Map<?, ?>) python.get(0).getSettings()).get("pylsp");
        assertFalse(pylsp.containsKey("auto_pop_completion"));
        Map<?, ?> plugins = (Map<?, ?>) pylsp.get("plugins");
        assertEquals("/synthetic/project/.venv", ((Map<?, ?>) plugins.get("jedi")).get("environment"));
        assertEquals(new java.math.BigDecimal("23"), ((Map<?, ?>) plugins.get("unknown")).get("value"));
    }
}
