@TemplateRegistrations({
    @TemplateRegistration(
            folder = "Python",
            content = "Python.py",
            displayName = "#Python_file",
            description = "PythonDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "EmptyPython.py",
            displayName = "#Python_file_1",
            description = "PythonDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "PythonUnittest.py",
            displayName = "#Python_Unittest_file",
            description = "PythonUnitTestDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "PythonPytest.py",
            displayName = "#Python_Pytest_file",
            description = "PythonPyTestDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    )
})
@NbBundle.Messages(
        value = {
            "OptionsCategory_Name_PythonOptions=Python",
            "OptionsExport_LanguageTools=Formatter, linters and language server",
            "OptionsExport_InterpretersAndVariables=Interpreters and variables",
            "Python_file=Python File",
            "Python_file_1=Empty Python File",
            "Python_Unittest_file=Python Unit Test File",
            "Python_Pytest_file=Python PyTest File"
        }
)
package org.netbeans.modules.python;

import org.netbeans.api.templates.TemplateRegistration;
import org.netbeans.api.templates.TemplateRegistrations;
import org.openide.util.NbBundle;
