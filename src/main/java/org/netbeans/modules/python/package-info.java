@TemplateRegistrations({
    @TemplateRegistration(
            folder = "Python",
            content = "Python.py",
            position = 200,
            displayName = "#Python_file",
            description = "PythonDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "EmptyPython.py",
            position = 100,
            displayName = "#Python_file_1",
            description = "EmptyPythonDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "PythonUnittest.py",
            position = 400,
            displayName = "#Python_Unittest_file",
            description = "PythonUnitTestDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "PythonPytest.py",
            position = 300,
            displayName = "#Python_Pytest_file",
            description = "PythonPyTestDescription.html",
            createHandlerClass = org.netbeans.api.templates.CreateFromTemplateHandler.class,
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "PythonStub.pyi",
            position = 500,
            displayName = "#Python_Stub_file",
            description = "PythonStubDescription.html",
            scriptEngine = "freemarker",
            requireProject = false
    ),
    @TemplateRegistration(
            folder = "Python",
            content = "setup.py",
            position = 600,
            displayName = "#Python_Setup_file",
            description = "PythonSetupDescription.html",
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
            "Python_Pytest_file=Python PyTest File",
            "Python_Stub_file=Python Stub File",
            "Python_Setup_file=Python Setup Script"
        }
)
package org.netbeans.modules.python;

import org.netbeans.api.templates.TemplateRegistration;
import org.netbeans.api.templates.TemplateRegistrations;
import org.openide.util.NbBundle;
