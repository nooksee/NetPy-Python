package org.netbeans.modules.python.options;

import java.awt.Point;
import java.util.HashSet;
import javax.swing.DefaultListModel;
import org.junit.Test;
import static org.junit.Assert.*;

public class PythonLspServerConfigsPanelTest {
    static PythonLspServerConfigsPanel.PackageRow row(DefaultListModel<PythonLspServerConfigsPanel.PackageRow> model, String id) {
        for (int i = 0; i < model.size(); i++) { if (id.equals(model.get(i).distribution)) { return model.get(i); } }
        throw new AssertionError(id);
    }
    @Test public void rowsGroupEveryOtherPackageWithoutPynguin() {
        var model = PythonLspServerConfigsPanel.packageRows("");
        assertEquals(17, model.size());
        assertTrue(model.get(0).heading());
        assertTrue(model.get(10).heading());
        var names = new HashSet<String>();
        for (int i = 0; i < model.size(); i++) {
            var r = model.get(i);
            assertFalse(r.label.toLowerCase().contains("pynguin"));
            if (!r.heading()) { assertTrue(names.add(r.distribution)); assertFalse(r.installed); }
        }
        assertEquals(15, names.size());
        for (String id : PythonLspServerConfigsPanel.PACKAGES) {
            assertTrue(names.contains(id.equals("pylsp") ? "python-lsp-server" : id));
        }
    }
    @Test public void statusUsesExactNormalizedDistributionNotImportsOrSubstrings() {
        var model = PythonLspServerConfigsPanel.packageRows("Package Version\n------- -------\nPYTHON_LSP.SERVER 1.2\npython-lsp-ruff-extra 2.0\npython-lsp-black 1.0\nIPYTHON 9.1\nisort 6.0\npylsp 1.0\n");
        assertTrue(row(model, "python-lsp-server").installed);
        assertFalse(row(model, "python-lsp-ruff").installed);
        assertFalse(row(model, "black").installed);
        assertTrue(row(model, "python-lsp-black").installed);
        assertTrue(row(model, "ipython").installed);
        assertTrue(row(model, "isort").installed);
        assertFalse(row(model, "python-lsp-isort").installed);
        assertFalse(row(PythonLspServerConfigsPanel.packageRows("pylsp 1.0\npython-lsp-server-extra 1.0\n"), "python-lsp-server").installed);
    }
    @Test public void bothActionsUseCanonicalTargetAndKeepTheExistingSinglePackageArguments() {
        for (String text : new String[]{"", "python-lsp-server 1.0\n"}) {
            var r = row(PythonLspServerConfigsPanel.packageRows(text), "python-lsp-server");
            assertArrayEquals(new String[]{"/invented/python", "-m", "pip", "install", "--upgrade", "python-lsp-server"},
                    PythonLspServerConfigsPanel.packageCommand("/invented/python", r));
        }
    }
    @Test public void headingsAndAbsentRowsHaveNoCommand() {
        var rows = PythonLspServerConfigsPanel.packageRows("");
        assertNull(PythonLspServerConfigsPanel.packageCommand("/invented/python", rows.get(0)));
        assertNull(PythonLspServerConfigsPanel.packageCommand("/invented/python", rows.get(10)));
        assertNull(PythonLspServerConfigsPanel.packageCommand("/invented/python", null));
    }
}
