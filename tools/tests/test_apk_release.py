"""Exercise the APK workflow in a throwaway Git repo, without Gradle or GitHub."""
from pathlib import Path
import hashlib
import re
import subprocess
import tempfile
import textwrap
import unittest


ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = (ROOT / ".github/workflows/build-apk.yml").read_text(encoding="utf-8")
PACKAGE = "com.rikkahub.l3hub.wfadnf"


def script(step: str) -> str:
    # Read only the named run block. Maintenance CI has no Python YAML dependency.
    body = WORKFLOW.split(f"      - name: {step}\n", 1)[1].split("\n      - ", 1)[0]
    block = body.split("        run: |\n", 1)[1]
    return textwrap.dedent(re.split(r"\n {0,9}\S", block, maxsplit=1)[0])


# Model gh's default refusal to replace an existing file. Keep the published
# notes separate so a failed upload cannot pass by writing RELEASE_NOTES.md.
FAKE_GH = r'''
gh() {
  [[ $1 == release && $3 == "$TAG" ]] || return 2
  echo "$*" >> calls
  case "$2" in
    view)
      [[ -d published ]] || return 1
      case "${5:-}" in
        body) cat notes ;;
        assets) ls published ;;
      esac ;;
    create|upload)
      if [[ $2 == create ]]; then mkdir published; fi
      for file in "${@:4}"; do
        [[ $file == --* ]] && break
        [[ ! -e published/${file##*/} || " $* " == *' --clobber '* ]] || return 3
        cp "$file" published/
      done
      if [[ $2 == create ]]; then cp RELEASE_NOTES.md notes; fi ;;
    edit) cp RELEASE_NOTES.md notes ;;
    delete-asset) rm -- "published/$4" ;;
    *) return 2 ;;
  esac
}
'''


class ApkReleaseTest(unittest.TestCase):
    def setUp(self) -> None:
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.env = {
            "HOME": temp.name, "PATH": "/usr/bin:/bin", "GIT_CONFIG_NOSYSTEM": "1",
            "GITHUB_ENV": str(self.repo / "env"), "GITHUB_OUTPUT": str(self.repo / "out"),
            "GITHUB_EVENT_NAME": "push", "GITHUB_REPOSITORY": "test/L3Hub",
            "GITHUB_SERVER_URL": "https://example.invalid", "APK_PACKAGE": PACKAGE,
        }
        self.git("init", "-q")
        (self.repo / "app").mkdir()
        (self.repo / "dist").mkdir()
        self.commit(406)
        self.git("tag", "v3.4.0.1")
        self.commit(406)

    def git(self, *args: str) -> str:
        return subprocess.run(
            ["git", "-c", "user.name=CI", "-c", "user.email=ci@example.invalid", *args],
            cwd=self.repo, env=self.env, check=True, capture_output=True, text=True,
        ).stdout.strip()

    def commit(self, code: int) -> None:
        (self.repo / "app/build.gradle.kts").write_text(f'versionCode = {code}\nversionName = "L.3.4.0.1"\n')
        self.git("add", "app/build.gradle.kts")
        self.git("commit", "--allow-empty", "-qm", "change")

    def step(self, name: str, *, fail: bool = False, **env: str) -> None:
        self.env.update(env)
        output = self.repo / "env"
        output.write_text("")
        program = (FAKE_GH if name == "Publish release" else "") + script(name)
        result = subprocess.run(["bash", "-c", program], cwd=self.repo, env=self.env,
                                text=True, capture_output=True, timeout=15)
        self.assertEqual(result.returncode != 0, fail, f"{name}: {result.stdout} {result.stderr}")
        for line in output.read_text().splitlines():
            key, value = line.split("=", 1)
            self.env[key] = value

    def test_published_builds_share_identity_but_manual_debug_stays_separate(self) -> None:
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn(f'applicationId = "{PACKAGE}"\n', gradle)
        self.assertIn('applicationIdSuffix = ".debug"', gradle)
        self.assertNotIn("appIdSuffix", WORKFLOW + gradle)
        self.assertNotIn('appLabel', WORKFLOW + gradle)
        for path in (ROOT / 'app/src').glob('*/res/values*/strings.xml'):
            for label in re.findall(r'<string name="app_name">(.*?)</string>', path.read_text()):
                self.assertEqual(label, 'LWA', path)
        for tag in ['v3.4.0.1', 'Canary-Build', 'Nightly-Build', 'v3.4.0-preview.1', 'v3.4.0-canary.1']:
            with self.subTest(tag=tag):
                self.step("Resolve build parameters", GITHUB_EVENT_NAME="push",
                          REF_NAME=tag, INPUT_VARIANT="")
                self.assertEqual(self.env["VARIANT"], "release")
                self.step("Resolve build parameters", GITHUB_EVENT_NAME="workflow_dispatch",
                          INPUT_TAG=tag, INPUT_VARIANT="debug", fail=True)
        self.step("Resolve build parameters", INPUT_TAG="", INPUT_VARIANT="auto")
        self.assertEqual(self.env["VARIANT"], "debug")
        self.step("Resolve build parameters", INPUT_VARIANT="release")
        self.assertEqual(self.env["VARIANT"], "release")

    def test_verify_checks_the_actual_apk_before_publishing(self) -> None:
        tools = self.repo / "build-tools/37.0.0"
        tools.mkdir(parents=True)
        for name, body in {
            "aapt2": '''case "$2" in
                  packagename) echo "$PKG" ;;
                  badging) echo "package: name='$PKG' versionCode='$CODE' versionName='L.3.4.0.1'" ;;
                  *) exit 1 ;;
                esac''',
            "apksigner": 'echo "Signer #1 certificate SHA-256 digest: $CERT"',
        }.items():
            path = tools / name
            path.write_text("#!/bin/bash\n" + body + "\n")
            path.chmod(0o700)
        (self.repo / "dist/sample.apk").touch()
        cert = re.findall(r"want_cert=([0-9a-f]{64})", script("Verify APK"))[0]
        self.env.update(ANDROID_HOME=str(self.repo), APP_VERSION_CODE="406", APK_NAME="sample.apk")
        for tag, suffix in [("Canary-Build", ".canary"), ("Nightly-Build", ".debug")]:
            with self.subTest(tag=tag):
                self.step("Resolve build parameters", REF_NAME=tag)
                self.step("Verify APK", PKG=PACKAGE, CODE="406", CERT=cert.upper())
                self.assertEqual(self.env["CERT_SHA256"], cert)
                self.step("Verify APK", PKG=PACKAGE + suffix, fail=True)
                self.step("Verify APK", PKG=PACKAGE, CODE="405", fail=True)
                self.step("Verify APK", CODE="406", CERT="a" * 64, fail=True)
        self.step("Resolve build parameters", GITHUB_EVENT_NAME="workflow_dispatch", INPUT_TAG="")
        self.step("Verify APK", PKG=PACKAGE + ".debug")
        self.assertEqual(self.env["APK_PACKAGE"], PACKAGE + ".debug")

    def test_version_floor_and_stable_increment(self) -> None:
        self.git("tag", "v3.4.0")
        self.step("Resolve build parameters", REF_NAME="v3.4.0")
        self.step("Check version against tag", fail=True)  # Equal is not enough for Stable.
        self.commit(405)
        self.git("tag", "Canary-Build")
        self.step("Resolve build parameters", REF_NAME="Canary-Build")
        self.step("Check version against tag", fail=True)
        self.step("Resolve build parameters", GITHUB_EVENT_NAME="schedule")
        self.step("Check version against tag", fail=True)

    def test_only_rolling_canary_changes_the_filename(self) -> None:
        for tag in ("v3.4.0.1", "v3.4.0-canary.1", "v3.4.0-preview.1", ""):
            with self.subTest(tag=tag):
                self.step("Resolve build parameters", GITHUB_EVENT_NAME="workflow_dispatch",
                          INPUT_TAG=tag, INPUT_VARIANT="auto")
                self.step("Name APK", APP_VERSION="L.3.4.0.1")
                self.assertEqual(self.env["APK_NAME"], f"LWA-{tag or 'L.3.4.0.1'}-arm64-v8a.apk")

    def publish(self, run: int, attempt: int, *, fail: bool = False) -> str:
        self.step("Name APK", GITHUB_RUN_NUMBER=str(run), GITHUB_RUN_ATTEMPT=str(attempt))
        apk = self.env["APK_NAME"]
        (self.repo / "dist" / apk).write_bytes(f"{run}.{attempt}".encode())
        self.step("Collect APK")
        self.step("Publish release", fail=fail)
        if not fail:
            digest = hashlib.sha256((self.repo / 'published' / apk).read_bytes()).hexdigest()
            self.assertIn(f'APK SHA-256（{apk}）：`{digest}`', (self.repo / 'notes').read_text())
            self.assertNotIn('.sha256', WORKFLOW)
            self.assertIn(f'/releases/download/{self.env["TAG"]}/{apk}', (self.repo / "notes").read_text())
        return apk

    def test_canary_sync_creates_and_moves_only_the_rolling_tag(self) -> None:
        # Both commits already exist on the server when the workflow runs.
        self.git("clone", "--bare", "--shared", "-q", ".", "origin.git")
        self.git("remote", "add", "origin", "origin.git")
        stable = self.git("rev-parse", "v3.4.0.1")
        for code in (406, 407):
            self.commit(code)
            self.git("push", "origin", "HEAD:refs/heads/master")
            self.step("Sync Canary-Build")
            self.assertEqual(self.git("--git-dir=origin.git", "rev-parse", "Canary-Build"),
                             self.git("rev-parse", "HEAD"))
            self.assertEqual(self.git("--git-dir=origin.git", "rev-parse", "v3.4.0.1"), stable)

    def test_canary_notes_use_the_built_commit_even_if_the_tag_moves(self) -> None:
        built = self.git("rev-parse", "HEAD")
        self.commit(407)
        self.git("tag", "Canary-Build")
        self.git("checkout", "--detach", built)
        self.step("Resolve build parameters", GITHUB_EVENT_NAME="workflow_dispatch", INPUT_TAG="Canary-Build")
        self.step("Check version against tag")
        self.publish(123, 1)
        notes = (self.repo / "notes").read_text()
        self.assertIn(f"head={built} -->", notes)
        self.assertIn(f"/compare/v3.4.0.1...{built}", notes)

    def test_canary_appends_even_on_rerun_and_fails_closed_on_collision(self) -> None:
        self.git("tag", "Canary-Build")
        self.step("Resolve build parameters", REF_NAME="Canary-Build")
        self.step("Check version against tag")
        published = self.repo / "published"
        first = self.publish(123, 1)
        legacy = published / "L3Hub-Canary-Build-arm64-v8a.apk"
        legacy.write_bytes(b"legacy")
        retry = self.publish(123, 2)
        self.assertEqual(retry, "LWA-v3.4.0.1.canary-123.2-arm64-v8a.apk")
        self.assertIn("artifact=" + retry.removesuffix(".apk"), (self.repo / "out").read_text())
        self.commit(407)
        self.git("tag", "-f", "Canary-Build")
        self.step("Check version against tag")
        latest = self.publish(124, 1)
        notes = (self.repo / "notes").read_text()
        self.assertIn("<!-- canary:from=", notes)
        self.publish(123, 1, fail=True)
        self.assertEqual((self.repo / "notes").read_text(), notes)
        self.assertEqual(legacy.read_bytes(), b"legacy")
        self.assertEqual({p.name for p in published.iterdir()}, {legacy.name, first, retry, latest})
        self.assertNotRegex((self.repo / "calls").read_text(), r"--clobber|delete-asset")

    def test_scheduled_nightly_still_replaces_one_apk(self) -> None:
        self.step("Resolve build parameters", GITHUB_EVENT_NAME="schedule")
        self.assertEqual((self.env["TAG"], self.env["VARIANT"]), ("Nightly-Build", "release"))
        self.step("Check version against tag")
        name = self.publish(123, 1)
        self.assertEqual(name, "LWA-Nightly-Build-arm64-v8a.apk")
        self.assertEqual(self.publish(124, 1), name)
        self.assertEqual((self.repo / "published" / name).read_bytes(), b"124.1")
        self.assertIn("<!-- nightly:from=", (self.repo / "notes").read_text())
