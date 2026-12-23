package org.netbeans.modules.python;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import org.apache.commons.lang3.StringUtils;
import org.netbeans.api.queries.SharabilityQuery;
import org.netbeans.spi.queries.SharabilityQueryImplementation2;

/**
 *
 * @author albilu
 */
public class PythonSharabilityQuery implements SharabilityQueryImplementation2 {

    private final Path metadataDir;

    public PythonSharabilityQuery(URI projectRoot) {
        Path root = localPath(projectRoot);
        metadataDir = root == null ? null : root.resolve("nbproject");
    }

    @Override
    public SharabilityQuery.Sharability getSharability(URI uri) {
        Path path = metadataDir == null ? null : localPath(uri);
        if (path != null && path.startsWith(metadataDir)) {
            boolean directory = path.equals(metadataDir);
            if (!directory && !path.equals(metadataDir.resolve("project.properties"))) {
                return SharabilityQuery.Sharability.NOT_SHARABLE;
            }
            EntryKind parent = entryKind(metadataDir);
            if (parent != EntryKind.DIRECTORY && parent != EntryKind.MISSING) {
                return SharabilityQuery.Sharability.NOT_SHARABLE;
            }
            if (directory) {
                // Keep child queries in the ZIP walk and preserve prospective Git classification.
                return SharabilityQuery.Sharability.MIXED;
            }
            // A direct query for the file must not pass through a rejected metadata parent.
            EntryKind file = parent == EntryKind.MISSING ? EntryKind.MISSING : entryKind(path);
            if (file == EntryKind.REGULAR || file == EntryKind.MISSING) {
                return SharabilityQuery.Sharability.SHARABLE;
            }
            return SharabilityQuery.Sharability.NOT_SHARABLE;
        }
        if (StringUtils.endsWithAny(uri.toString().replaceFirst("/$", ""), PythonUtility.EXCLUDED_DIRS)
                || uri.toString().endsWith("-project.properties")) {
            return SharabilityQuery.Sharability.NOT_SHARABLE;
        } else {
            return SharabilityQuery.Sharability.UNKNOWN;
        }
    }

    private enum EntryKind {
        MISSING, DIRECTORY, REGULAR, REJECTED
    }

    private static EntryKind entryKind(Path path) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isDirectory()) {
                return EntryKind.DIRECTORY;
            }
            return attrs.isRegularFile() ? EntryKind.REGULAR : EntryKind.REJECTED;
        } catch (NoSuchFileException ex) {
            return EntryKind.MISSING;
        } catch (IOException | SecurityException ex) {
            return EntryKind.REJECTED;
        }
    }

    private static Path localPath(URI uri) {
        if ("file".equalsIgnoreCase(uri.getScheme())) {
            try {
                return Path.of(uri).normalize();
            } catch (IllegalArgumentException ex) {
                // Keep the existing URI policy for paths outside the local filesystem.
            }
        }
        return null;
    }

}
