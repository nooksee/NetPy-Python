package org.netbeans.modules.python.repl;

import com.jediterm.pty.PtyProcessTtyConnector;
import com.jediterm.terminal.TtyConnector;
import com.jediterm.terminal.ui.UIUtil;
import com.pty4j.PtyProcess;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.project.PythonProject;

/**
 *
 * @author albilu
 */
public class PythonTerminalConnector {

    // Sending input before Bash starts readline allows both the PTY and
    // readline to echo it. Run the activation at non-login Bash startup instead.
    private static final String BASH_VENV_STARTUP = """
            exec "$1" --rcfile /dev/fd/3 -is -- "$2" 3<<'NETPY_VENV_RC'
            exec 3<&-
            __netpy_venv_activation=$1
            set --
            if [[ -r ~/.bashrc ]]; then
                . ~/.bashrc
            fi
            builtin printf 'source %q\\n' "$__netpy_venv_activation"
            builtin source "$__netpy_venv_activation"
            unset __netpy_venv_activation
            NETPY_VENV_RC
            """;

    public static TtyConnector createTtyConnector(String type,
            PythonProject project) {
        try {
            Map<String, String> envs = PythonUtility.getEnvs();
            String[] command;

            if (!UIUtil.isWindows) {
                envs.put("TERM", "xterm-256color");
            }

            if (type.equals("ptpython")) {
                command = new String[]{/*osShell[0], osShell[1],*/
                    PythonUtility.getLspPythonExe(), "-m", "ptpython"};
            } else if (type.equals("ipython")) {
                command = new String[]{/*osShell[0], osShell[1],*/
                    //                    "ipython"
                    PythonUtility.getLspPythonExe(), "-m", "IPython"
                };
            } else if (type.equals(PythonProject.POETRY)) {
                command = new String[]{/*osShell[0], osShell[1],*/
                    //                    "ipython"
                    PythonUtility.getProjectPythonExe(project.getProjectDirectory()), "-m", "poetry",
                    "shell"
                };

            } else {
                String[] osShell = PythonUtility.getOsShell();
                var projectPath = Paths.get(project.getProjectDirectory().getPath());
                boolean bashStartup = type.equals("venv") && UIUtil.isLinux
                        && Files.isDirectory(Paths.get("/dev/fd")) && Paths.get(osShell[0]).endsWith("bash");
                if (bashStartup) {
                    command = new String[]{"/bin/sh", "-c", BASH_VENV_STARTUP,
                        "netpy-venv", osShell[0], projectPath.resolve(".venv/bin/activate").toString()};
                } else if (UIUtil.isWindows) {
                    command = new String[]{osShell[0]};
                } else if (UIUtil.isMac) {
                    command = new String[]{osShell[0], "--login"};
                } else {
                    command = new String[]{osShell[0]};

                }
                com.pty4j.PtyProcessBuilder processBuilder = new com.pty4j.PtyProcessBuilder()
                        .setCommand(command)
                        .setEnvironment(envs)
                        .setConsole(false)
                        .setWindowsAnsiColorEnabled(true)
                        .setDirectory(projectPath.toString());

                PtyProcess process = /*PtyProcess.exec(command, envs, project
                        .getProjectDirectory().getPath())*/ processBuilder.start();
                PtyProcessTtyConnector loggingPtyProcessTtyConnector
                        = new PtyProcessTtyConnector(process,
                                Charset.forName("UTF-8"));
                if (!bashStartup) {
                    loggingPtyProcessTtyConnector.write(UIUtil.isWindows
                            ? projectPath.resolve(".venv\\Scripts\\activate.bat").toString()
                            : "source " + projectPath.resolve(".venv/bin/activate").toString());
                    loggingPtyProcessTtyConnector.write(new byte[]{process
                        .getEnterKeyCode()});
                }

                return loggingPtyProcessTtyConnector;
            }

            com.pty4j.PtyProcessBuilder processBuilder = new com.pty4j.PtyProcessBuilder();

            processBuilder.setCommand(command);
            processBuilder.setEnvironment(envs);
            processBuilder.setConsole(false);
            processBuilder.setWindowsAnsiColorEnabled(true);
            if (project != null) {
                processBuilder.setDirectory(Paths.get(project
                        .getProjectDirectory().getPath()).toString());
            }

            PtyProcess process = /*PtyProcess.exec(command, envs, null)*/ processBuilder.start();

            return new PtyProcessTtyConnector(process,
                    Charset.forName("UTF-8"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

}
