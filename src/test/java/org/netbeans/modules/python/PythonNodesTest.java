package org.netbeans.modules.python;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.Rule;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.NodeList;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Children;
import org.openide.nodes.FilterNode;
import org.openide.nodes.Node;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

public class PythonNodesTest {

    @Rule
    public final TestRuntime.IsolatedServices services = new TestRuntime.IsolatedServices();

    @Test
    public void filtersActualCacheTypesAndNotDecoratedNames() throws Exception {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        FileObject cache = root.createFolder("__pycache__");
        FileObject bytes = root.createData("compiled.pyc");
        FileObject text = root.createData("main.txt");
        FileObject folder = root.createFolder("examples.pyc");
        FileObject similar = root.createData("compiled.pyc.txt");
        FileObject control = root.createFolder("ordinary").createData("__pycache__");
        Children.Array children = new Children.Array();
        children.add(new Node[]{labelled(cache, "Normal Source"), labelled(bytes, "Notes"),
            labelled(text, "__pycache__"), labelled(folder, "compiled.pyc"),
            labelled(similar, "Compiled"), labelled(control, "Cache")});
        Node original = new AbstractNode(children);
        Node branch = filtered(original);
        assertEquals(Set.of(text, folder, similar, control), files(branch));
        assertEquals(6, original.getChildren().getNodes(true).length);
    }

    @Test
    public void keepsDelegatesAndRefreshesAlreadyOpenedNestedFolders() throws Exception {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        FileObject nested = root.createFolder("nested");
        FileObject expected = nested.createData("keep.txt");
        FileObject raw = nested.createData("cached.pyc");
        FileObject cache = nested.createFolder("__pycache__");
        cache.createData("cached.pyc");
        Node original = DataObject.find(root).getNodeDelegate();
        Node view = filtered(original);
        Node shownFolder = find(view, nested);
        assertNotNull(shownFolder);
        assertEquals(Set.of(expected), files(shownFolder));
        assertEquals(Arrays.asList(DataObject.find(nested).getNodeDelegate().getActions(false)),
                Arrays.asList(shownFolder.getActions(false)));
        assertSame(DataObject.find(expected), find(shownFolder, expected).getLookup().lookup(DataObject.class));
        assertEquals(Set.of(expected, raw, cache), files(find(original, nested)));

        FileObject late = nested.createData("late.pyc");
        FileObject directory = nested.createFolder("level");
        FileObject deepCache = directory.createFolder("__pycache__");
        deepCache.createData("after.pyc");
        FileObject script = directory.createData("after.txt");
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!files(shownFolder).contains(directory) && System.nanoTime() < until) {
            Thread.sleep(20);
        }
        assertEquals(Set.of(expected, directory), files(shownFolder));
        assertEquals(Set.of(script), files(find(shownFolder, directory)));
        assertTrue(late.isValid() && deepCache.isValid());
    }

    @Test
    public void refreshesBothCacheTypesInBothDirectionsFromRenameAlone() throws Exception {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        FileObject parent = root.createFolder("parent");
        FileObject directory = parent.createFolder("ordinary");
        FileObject child = directory.createData("control.txt");
        FileObject file = parent.createData("visible.txt");
        Node original = DataObject.find(root).getNodeDelegate();
        Node view = filtered(original);
        Node branch = find(view, parent);
        assertEquals(Set.of(directory, file), files(branch));
        rename(directory, "__pycache__", null);
        awaitFiles(branch, Set.of(file));
        rename(file, "hidden", "pyc");
        awaitFiles(branch, Set.of());
        assertEquals(Set.of(directory, file), files(find(original, parent)));
        rename(directory, "recovered", null);
        awaitFiles(branch, Set.of(directory));
        assertEquals(Set.of(child), files(find(branch, directory)));
        rename(file, "recovered", "txt");
        awaitFiles(branch, Set.of(directory, file));
        assertSame(DataObject.find(file), find(branch, file).getLookup().lookup(DataObject.class));
    }

    @Test
    public void refreshTracksTheCurrentRootAfterRebinding() throws Exception {
        FileObject fs = FileUtil.createMemoryFileSystem().getRoot();
        FileObject first = fs.createFolder("first");
        FileObject second = fs.createFolder("second");
        FileObject old = first.createData("old.txt");
        FileObject current = second.createData("new.pyc");
        Node original = DataObject.find(first).getNodeDelegate();
        var children = new PythonNodes.CacheChildren(original);
        Node view = new FilterNode(original, children);
        assertEquals(Set.of(old), files(view));
        children.replaceOriginal(DataObject.find(second).getNodeDelegate());
        awaitFiles(view, Set.of());
        rename(old, "old", "pyc");
        rename(current, "new", "txt");
        awaitFiles(view, Set.of(current));
        rename(current, "new", "pyc");
        awaitFiles(view, Set.of());
    }

    @Test
    public void keepsSourcesRootFolderIdentity() throws Exception {
        assertOrdinaryFolderIdentity(false, false);
    }

    @Test
    public void keepsSourcesNestedFolderIdentity() throws Exception {
        assertOrdinaryFolderIdentity(false, true);
    }

    @Test
    public void keepsTestsRootFolderIdentity() throws Exception {
        assertOrdinaryFolderIdentity(true, false);
    }

    @Test
    public void keepsTestsNestedFolderIdentity() throws Exception {
        assertOrdinaryFolderIdentity(true, true);
    }

    private static void assertOrdinaryFolderIdentity(boolean tests, boolean nested) throws Exception {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        Project project = new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return root;
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
        FileObject parent = nested ? root.createFolder("package") : root;
        FileObject folder = parent.createFolder("ordinary");
        FileObject child = folder.createData("control.txt");
        Node view = tests ? new PythonNodes.PythonTestNodeFactory.TestFilesNode(project, root)
                : firstNode(PythonNodes.sourceNode().createNodes(project));
        Node branch = nested ? find(view, parent) : view;
        assertNotNull(branch);
        Node before = find(branch, folder);
        assertNotNull(before);
        assertEquals(Set.of(child), files(before));

        rename(folder, "renamed", null);
        awaitFiles(branch, Set.of(folder));
        // The watch can post a later refresh; keep checking the object through that window.
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        do {
            assertSame(before, find(branch, folder));
            Thread.sleep(20);
        } while (System.nanoTime() < until);
        assertEquals("renamed", before.getName());
        assertEquals(Set.of(child), files(before));

        rename(folder, "__pycache__", null);
        awaitFiles(branch, Set.of());
        rename(folder, "visible", null);
        awaitFiles(branch, Set.of(folder));
        assertEquals(Set.of(child), files(find(branch, folder)));
    }

    private static <T> Node firstNode(NodeList<T> nodes) {
        return nodes.node(nodes.keys().get(0));
    }

    private static void rename(FileObject file, String name, String ext) throws Exception {
        try (var lock = file.lock()) {
            file.rename(lock, name, ext);
        }
    }

    private static void awaitFiles(Node branch, Set<FileObject> expected) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        Set<FileObject> actual = files(branch);
        while (!actual.equals(expected) && System.nanoTime() < until) {
            Thread.sleep(20);
            actual = files(branch);
        }
        assertEquals(expected, actual);
    }

    private static Node filtered(Node original) {
        return new FilterNode(original, new PythonNodes.CacheChildren(original));
    }

    private static Node labelled(FileObject file, String label) throws Exception {
        return new FilterNode(DataObject.find(file).getNodeDelegate(), Children.LEAF,
                Lookups.singleton(DataObject.find(file))) {
            @Override
            public String getDisplayName() {
                return label;
            }
        };
    }

    private static Set<FileObject> files(Node node) {
        return Arrays.stream(node.getChildren().getNodes(true))
                .map(child -> child.getLookup().lookup(DataObject.class).getPrimaryFile())
                .collect(Collectors.toSet());
    }

    private static Node find(Node node, FileObject file) {
        return Arrays.stream(node.getChildren().getNodes(true))
                .filter(child -> file.equals(child.getLookup().lookup(FileObject.class)))
                .findFirst().orElse(null);
    }
}
