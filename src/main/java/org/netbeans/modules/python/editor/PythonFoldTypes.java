package org.netbeans.modules.python.editor;

import java.util.Collection;
import java.util.List;
import org.netbeans.api.editor.fold.FoldType;
import org.netbeans.api.editor.mimelookup.MimeRegistration;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.spi.editor.fold.FoldTypeProvider;

/** The types produced by the existing stock LSP fold manager. */
@MimeRegistration(mimeType = PythonUtility.PYTHON_MIME_TYPE, service = FoldTypeProvider.class)
public final class PythonFoldTypes implements FoldTypeProvider {
    @Override
    @SuppressWarnings("rawtypes")
    public Collection getValues(Class type) {
        return type == FoldType.class ? List.of(FoldType.CODE_BLOCK, FoldType.COMMENT, FoldType.IMPORT) : List.of();
    }

    @Override
    public boolean inheritable() {
        return false;
    }
}
