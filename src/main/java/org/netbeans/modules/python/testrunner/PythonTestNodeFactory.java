/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package org.netbeans.modules.python.testrunner;

import java.awt.event.ActionEvent;
import java.io.File;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.apache.commons.lang3.math.NumberUtils;
import org.netbeans.api.project.Project;
import org.netbeans.modules.gsf.testrunner.api.Testcase;
import org.netbeans.modules.gsf.testrunner.ui.api.CallstackFrameNode;
import org.netbeans.modules.gsf.testrunner.ui.api.TestMethodNode;
import org.netbeans.modules.gsf.testrunner.ui.api.TestsuiteNode;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.nodes.Node;
import org.openide.text.Line;
import org.openide.util.Exceptions;

/**
 *
 * @author albilu
 */
public class PythonTestNodeFactory extends org.netbeans.modules.gsf.testrunner.ui.api.TestRunnerNodeFactory {

    @Override
    public Node createTestMethodNode(Testcase tstcs, Project prjct) {
        return new PythonTestMethodNode(tstcs, prjct);
    }

    @Override
    public Node createCallstackFrameNode(String string, String string1) {
        return new PythonCallstackFrameNode(string, string1);
    }

    @Override
    public TestsuiteNode createTestSuiteNode(String string, boolean bln) {
        return new PythonTestSuiteNode(string, bln);
    }

    private static class PythonTestMethodNode extends TestMethodNode {

        Testcase testcase;
        Project project;

        public PythonTestMethodNode(Testcase testcase, Project project) {
            super(testcase, project);
            this.testcase = testcase;
            this.project = project;
        }

        @Override
        public Action getPreferredAction() {
            return new PythonJumpTestAction(testcase.getLocation());
        }

    }

    private static class PythonCallstackFrameNode extends CallstackFrameNode {

        public PythonCallstackFrameNode(String frameInfo, String displayName) {
            super(frameInfo, displayName);
        }

        @Override
        public Action getPreferredAction() {
            int start = frameInfo.indexOf(" (");
            if (start >= 0 && frameInfo.endsWith(")")) {
                String where = frameInfo.substring(start + 2, frameInfo.length() - 1);
                if (where.contains("##")) {
                    return new PythonJumpTestAction(where);
                }
            }
            if (frameInfo.matches(".+##[0-9]+")) {
                return new PythonJumpTestAction(frameInfo);
            }
            return super.getPreferredAction();
        }

    }

    private static class PythonTestSuiteNode extends TestsuiteNode {

        public PythonTestSuiteNode(String suiteName, boolean filtered) {
            super(suiteName, filtered);
        }

    }

    private static class PythonJumpTestAction extends AbstractAction {

        final String loc;

        public PythonJumpTestAction(String loc) {
            this.loc = loc;
        }

        @Override
        public void actionPerformed(ActionEvent ae) {
            int separator = loc == null ? -1 : loc.lastIndexOf("##");
            if (separator > 0) {

                SwingUtilities.invokeLater(() -> {
                    try {
                        FileObject toFileObject = FileUtil.toFileObject(new File(loc.substring(0, separator)));
                        if (toFileObject != null) {
                            DataObject dobj = DataObject.find(toFileObject);
                            if (dobj != null) {
                                LineCookie lc = (LineCookie) dobj.getLookup().lookup(LineCookie.class);
                                if (lc == null) {/* cannot do it */ return;
                                }
                                Line.Set lines = lc.getLineSet();
                                if (lines.getLines().isEmpty()) { return; }
                                int line = Math.max(1, NumberUtils.toInt(loc.substring(separator + 2), 1)) - 1;
                                Line l = lines.getOriginal(Math.min(line, lines.getLines().size() - 1));
                                l.show(Line.ShowOpenType.OPEN, Line.ShowVisibilityType.FOCUS);
                            }
                        }
                    } catch (DataObjectNotFoundException ex) {
                        Exceptions.printStackTrace(ex);
                    }
                });
            }
        }

    }
}
