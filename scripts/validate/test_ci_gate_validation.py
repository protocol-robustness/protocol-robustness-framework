import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from ci_gate_validation import validate_root


class CiGateValidationTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "validation-root.json"
        self.root = {
            "schema_version": "validation-root.v1",
            "run_id": "run-42",
            "status": "passed",
            "suite_results": {
                "core": {"suite/id": "core", "run_id": "run-42", "status": "passed", "metrics": {"checks": 2, "passed": 2, "failed": 0, "warnings": 0}}
            },
            "metrics": {"checks": 2, "passed": 2, "failed": 0, "warnings": 0},
        }

    def tearDown(self):
        self.tmp.cleanup()

    def write(self):
        self.path.write_text(json.dumps(self.root), encoding="utf-8")

    def test_accepts_current_complete_result(self):
        self.write()
        self.assertTrue(validate_root(self.path, {"core"}, "run-42")[0])

    def test_missing_file_fails(self):
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_malformed_json_fails(self):
        self.path.write_text("{", encoding="utf-8")
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_empty_body_fails(self):
        self.path.write_text("", encoding="utf-8")
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_empty_and_unknown_status_fail(self):
        self.root["status"] = "unknown"
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])
        self.root["status"] = "passed"
        self.root["suite_results"] = {}
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_stale_or_incomplete_result_fails(self):
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-43")[0])
        self.assertFalse(validate_root(self.path, {"core", "other"}, "run-42")[0])

    def test_stale_suite_inside_current_root_fails(self):
        self.root["suite_results"]["core"]["run_id"] = "run-41"
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_failed_or_inconsistent_counts_fail(self):
        self.root["suite_results"]["core"]["status"] = "failed"
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])
        self.root["suite_results"]["core"]["status"] = "passed"
        self.root["metrics"]["passed"] = 1
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])

    def test_zero_checks_and_unpinned_expected_set_fail(self):
        self.root["suite_results"]["core"]["metrics"]["checks"] = 0
        self.root["metrics"]["checks"] = 0
        self.root["metrics"]["passed"] = 0
        self.write()
        self.assertFalse(validate_root(self.path, {"core"}, "run-42")[0])
        self.assertFalse(validate_root(self.path, set(), "run-42")[0])

    def test_emitter_to_gate_binds_current_run_and_real_checks(self):
        input_dir = Path(self.tmp.name) / "input"
        output_dir = Path(self.tmp.name) / "output"
        input_dir.mkdir()
        output_dir.mkdir()
        (input_dir / "suite-core.json").write_text(json.dumps({
            "suite/id": "core",
            "run_id": "run-42",
            "status": "passed",
            "status_keys": [], "error_keys": [], "warning_keys": [],
            "errors": [], "warnings": [],
            "metrics": {"checks": 3, "passed": 3, "failed": 0, "warnings": 0},
        }), encoding="utf-8")
        subprocess.run([
            sys.executable, "scripts/evidence/emit_validation_root.py",
            "--input-dir", str(input_dir), "--output-dir", str(output_dir), "--run-id", "run-42",
        ], check=True, capture_output=True, text=True)
        root_path = output_dir / "validation-root.json"
        self.assertTrue(validate_root(root_path, {"core"}, "run-42")[0])
        self.assertFalse(validate_root(root_path, {"core"}, "stale-run")[0])

    def test_emitter_marks_empty_inputs_inconclusive(self):
        input_dir = Path(self.tmp.name) / "empty-input"
        output_dir = Path(self.tmp.name) / "empty-output"
        input_dir.mkdir()
        output_dir.mkdir()
        subprocess.run([
            sys.executable, "scripts/evidence/emit_validation_root.py",
            "--input-dir", str(input_dir), "--output-dir", str(output_dir), "--run-id", "run-42",
        ], check=True, capture_output=True, text=True)
        result = validate_root(output_dir / "validation-root.json", {"core"}, "run-42")
        self.assertFalse(result[0])

    def test_public_test_sh_propagates_validation_root_failure(self):
        bin_dir = Path(self.tmp.name) / "bin"
        artifact_dir = Path(self.tmp.name) / "artifacts"
        bin_dir.mkdir()
        artifact_dir.mkdir()
        clojure = bin_dir / "clojure"
        clojure.write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
        clojure.chmod(0o755)
        env = dict(os.environ)
        env["PATH"] = f"{bin_dir}{os.pathsep}{env['PATH']}"
        env["PRF_ARTIFACT_DIR"] = str(artifact_dir)
        env["PRF_APPLICATION_ALIAS"] = "test"

        result = subprocess.run(
            ["bash", "scripts/test.sh", "dispute-resolution"],
            env=env, capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("CI Gate:", result.stdout)
        self.assertIn("status is not passed: 'inconclusive'", result.stdout)


if __name__ == "__main__":
    unittest.main()
