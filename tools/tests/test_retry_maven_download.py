"""Execute harmless fake build commands to verify the CI retry policy; never compile."""
import contextlib
import importlib.util
import io
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools/retry-maven-download.py"
spec = importlib.util.spec_from_file_location("retry_maven_download", SCRIPT)
retry = importlib.util.module_from_spec(spec)
spec.loader.exec_module(retry)
RATE_LIMIT = (
    "Could not GET 'https://repo.maven.apache.org/maven2/sh/calvin/reorderable/"
    "reorderable-android/3.1.0/reorderable-android-3.1.0.pom'. "
    "Received status code 429 from server: Too Many Requests"
)


class MavenDownloadRetryTest(unittest.TestCase):
    def execute(self, outputs, statuses):
        with tempfile.TemporaryDirectory() as directory:
            counter = Path(directory) / "attempt"
            # Arguments are passed verbatim, without a shell; paths with spaces are valid.
            command = [sys.executable, "-c", "\n".join([
                "from pathlib import Path",
                "import sys",
                "counter = Path(sys.argv[1])",
                "n = int(counter.read_text()) if counter.exists() else 0",
                "counter.write_text(str(n + 1))",
                f"print({outputs!r}[n], file=sys.stderr)",
                f"sys.exit({statuses!r}[n])",
            ]), str(counter)]
            output = io.StringIO()
            with patch.object(retry.time, "sleep") as sleep, contextlib.redirect_stdout(output):
                status = retry.run(command)
            return status, int(counter.read_text()), sleep.call_args_list, output.getvalue()

    def test_success_does_not_retry_even_with_429_in_output(self):
        status, attempts, sleeps, output = self.execute([RATE_LIMIT], [0])
        self.assertEqual((status, attempts, sleeps), (0, 1, []))
        self.assertIn(RATE_LIMIT, output)

    def test_transient_maven_rate_limit_retries_then_succeeds(self):
        status, attempts, sleeps, output = self.execute([RATE_LIMIT, "BUILD SUCCESSFUL"], [1, 0])
        self.assertEqual((status, attempts), (0, 2))
        self.assertEqual([call.args[0] for call in sleeps], [30])
        self.assertIn("retry 1/2", output)
        self.assertIn("BUILD SUCCESSFUL", output)

    def test_rate_limit_retries_are_bounded_and_preserve_exit_code(self):
        status, attempts, sleeps, _ = self.execute([RATE_LIMIT] * 3, [7] * 3)
        self.assertEqual((status, attempts), (7, 3))
        self.assertEqual([call.args[0] for call in sleeps], [30, 60])

    def test_non_rate_limit_errors_fail_immediately(self):
        for output in [
            "BUILD FAILED", "Configuration cache could not be cached",
            "Could not resolve missing:dependency:1.0", "HTTP 429",
            RATE_LIMIT.replace("repo.maven.apache.org", "untrusted.invalid"),
            RATE_LIMIT.replace("429", "404"), RATE_LIMIT.replace("429", "503"),
            RATE_LIMIT.replace("https://", "http://"),
        ]:
            with self.subTest(output=output):
                status, attempts, sleeps, _ = self.execute([output], [4])
                self.assertEqual((status, attempts, sleeps), (4, 1, []))

    def test_compilation_failure_is_not_retried_even_if_429_also_occurs(self):
        for error in [
            "e: file:///app/Foo.kt:1:1 Unresolved reference 'foo'.",
            "Compilation failed", "Compilation error",
            "Execution failed for task ':app:compileGithubReleaseKotlin'.",
        ]:
            with self.subTest(error=error):
                status, attempts, sleeps, _ = self.execute([RATE_LIMIT + "\n" + error], [1])
                self.assertEqual((status, attempts, sleeps), (1, 1, []))

    def test_non_download_failure_after_retry_stops_immediately(self):
        status, attempts, sleeps, _ = self.execute([RATE_LIMIT, "BUILD FAILED"], [1, 9])
        self.assertEqual((status, attempts), (9, 2))
        self.assertEqual([call.args[0] for call in sleeps], [30])

    def test_cli_requires_a_command(self):
        result = subprocess.run([sys.executable, "-B", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 2)
        self.assertIn("Usage:", result.stderr)

    def test_workflow_uses_retry_wrapper_only_for_build(self):
        workflow = (ROOT / ".github/workflows/build-apk.yml").read_text()
        self.assertEqual(workflow.count("python3 -B tools/retry-maven-download.py ./tools/build-apk.sh"), 1)
        self.assertNotIn("continue-on-error", workflow)
