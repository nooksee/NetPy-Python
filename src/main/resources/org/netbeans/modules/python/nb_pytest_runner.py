"""Run pytest with the project's interpreter and report to NetBeans Test Results."""

import collections
import json
import os
from pathlib import Path
import sys

# A script otherwise gets the server folder before the project on sys.path.
if sys.path and Path(sys.path[0]).resolve() == Path(__file__).resolve().parent:
    del sys.path[0]
sys.path.insert(0, os.getcwd())

try:
    import pytest
except ModuleNotFoundError as error:
    if error.name != "pytest":
        raise
    sys.exit(f"{sys.executable}: No module named pytest")


def location(path, line):
    return {"file": os.path.abspath(path), "line": line}


class Results:
    def __init__(self, output, token):
        self.output = output
        self.marker = f"%PYTEST-{token}% "
        self.counts = collections.Counter()
        self.pending = {}
        self.files = {}
        self.root = Path.cwd()
        self.working_dir = self.root
        self.started = False
        self.capture = True

    def emit(self, kind, **fields):
        self.output.write("\n" + self.marker + json.dumps(dict(type=kind, **fields)) + "\n")
        self.output.flush()

    def start(self, capture):
        if not self.started:
            self.started = True
            self.capture = capture
            self.emit("start", version=1, pytest=pytest.__version__, interpreter=sys.executable,
                      capture=capture)

    def pytest_configure(self, config):
        self.root = config.rootpath
        self.start(config.getoption("capture") != "no")

    def pytest_itemcollected(self, item):
        self.files[item.nodeid] = item.path

    def pytest_runtest_logstart(self, nodeid, location):
        self.pending[nodeid] = []
        file = self.files.get(nodeid, self.root / location[0])
        self.emit("begin", nodeid=nodeid, file=os.path.abspath(file),
                  line=location[1] + 1 if location[1] is not None else 1)

    @pytest.hookimpl(hookwrapper=True)
    def pytest_runtest_makereport(self, item, call):
        outcome = yield
        report = outcome.get_result()
        report.netbeans_file = str(item.path)
        report.netbeans_frames = []
        if report.failed and call.excinfo is not None:
            for entry in call.excinfo.traceback:
                if isinstance(entry.path, Path):
                    report.netbeans_frames.append(dict(location(entry.path, entry.lineno + 1),
                                                      function=entry.name))

    def pytest_runtest_logreport(self, report):
        phases = self.pending.get(report.nodeid)
        if phases is None:
            return
        phases.append(report)
        if report.when != "teardown":
            return
        del self.pending[report.nodeid]
        failures = [dict(phase=part.when, message=part.longreprtext, frames=part.netbeans_frames)
                    for part in phases if part.failed]
        status, message = "passed", ""
        if failures:
            first = failures[0]
            status = "failed" if first["phase"] == "call" else "error"
            message = first["message"]
        else:
            for part in phases:
                reason = getattr(part, "wasxfail", None)
                if part.skipped:
                    status = "skipped"
                    message = f"expected failure: {reason}" if reason is not None else part.longreprtext
                    break
                if part.passed and reason is not None:
                    message = f"unexpected pass: {reason}"
        # Pytest reports cumulative capture sections. The teardown snapshot contains them all.
        output = "".join(text for _, text in report.sections) if self.capture else ""
        self.counts[status] += 1
        _, line, description = report.location
        _, _, item = report.nodeid.partition("::")
        declaration, bracket, parameter = item.partition("[")
        class_name, _, name = declaration.rpartition("::")
        name = (name + bracket + parameter) if item else description
        self.emit("result", nodeid=report.nodeid, file=report.netbeans_file,
                  line=line + 1 if line is not None else 1, name=name, **{"class": class_name or None},
                  outcome=status, duration=sum(part.duration for part in phases),
                  message=message, failures=failures, output=output)

    @pytest.hookimpl(hookwrapper=True)
    def pytest_make_collect_report(self, collector):
        outcome = yield
        report = outcome.get_result()
        report.netbeans_file = collector.path

    def pytest_exception_interact(self, node, call, report):
        if call.when != "collect" or call.excinfo is None:
            return
        # Pytest can render a CollectError without reprcrash while preserving
        # the underlying SyntaxError, including its one-based source line.
        error = call.excinfo.value
        seen = set()
        while error is not None and id(error) not in seen:
            seen.add(id(error))
            if isinstance(error, SyntaxError) and error.filename and error.lineno:
                if not error.filename.startswith("<") and error.lineno > 0:
                    report.netbeans_syntax = location(self.working_dir / error.filename, error.lineno)
                    return
            error = error.__cause__ or error.__context__

    def pytest_collectreport(self, report):
        if report.failed:
            crash = getattr(report.longrepr, "reprcrash", None)
            file = os.path.abspath(getattr(report, "netbeans_file", self.root / (report.nodeid or ".")))
            where = getattr(report, "netbeans_syntax", None)
            if where is None:
                where = location(self.working_dir / crash.path, crash.lineno) if crash else location(file, 1)
            self.counts["collect_error"] += 1
            self.emit("collect_error", nodeid=report.nodeid, file=file,
                      location=where, message=report.longreprtext)


def main():
    token = os.environ.get("NETBEANS_PYTEST_TOKEN")
    if not token:
        sys.exit("nb_pytest_runner.py: missing run token")
    # Pytest can redirect fd 1 while it captures tests. Keep a separate stream for records.
    with os.fdopen(os.dup(sys.stdout.fileno()), "w", encoding="ascii") as output:
        results = Results(output, token)
        code = pytest.main(sys.argv[1:], plugins=[results])
        results.start(True)  # Argument errors can occur before pytest_configure.
        results.emit("end", exit=int(code), counts=dict(results.counts))
    return code


if __name__ == "__main__":
    sys.exit(main())
