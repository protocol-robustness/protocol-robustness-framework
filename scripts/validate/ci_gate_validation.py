#!/usr/bin/env python3
"""Fail-closed consumer for the validation-root artifact."""
import argparse
import json
import os
import sys
from pathlib import Path


def _nonnegative_int(value):
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


def validate_root(path, required_suites, expected_run_id=None):
    if not path.is_file():
        return False, f"required validation root is missing: {path}"
    try:
        with path.open(encoding="utf-8") as stream:
            root = json.load(stream)
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        return False, f"validation root is unreadable or malformed: {exc}"
    if not isinstance(root, dict):
        return False, "validation root must be a JSON object"
    if root.get("schema_version") != "validation-root.v1":
        return False, "unsupported or missing validation-root schema_version"
    if root.get("status") != "passed":
        return False, f"required validation root status is not passed: {root.get('status')!r}"
    run_id = root.get("run_id")
    if not isinstance(run_id, str) or not run_id.strip():
        return False, "validation root has no run_id"
    if expected_run_id and run_id != expected_run_id:
        return False, f"stale validation root run_id: expected {expected_run_id!r}, got {run_id!r}"
    if not required_suites:
        return False, "CI_VALIDATION_REQUIRED_SUITES must pin a nonempty expected suite set"

    suites = root.get("suite_results")
    if not isinstance(suites, dict) or not suites:
        return False, "validation root has no suite results"
    if set(required_suites) != set(suites):
        missing = sorted(set(required_suites) - set(suites))
        unexpected = sorted(set(suites) - set(required_suites))
        return False, f"validation suite set mismatch; missing={missing}, unexpected={unexpected}"

    aggregate = {"checks": 0, "passed": 0, "failed": 0, "warnings": 0}
    for suite_id, suite in suites.items():
        if not isinstance(suite_id, str) or not suite_id or not isinstance(suite, dict):
            return False, "suite_results contains an invalid suite entry"
        if suite.get("suite/id") != suite_id:
            return False, f"suite result identity mismatch for {suite_id!r}"
        if suite.get("run_id") != run_id:
            return False, f"suite {suite_id!r} is not bound to current run {run_id!r}"
        metrics = suite.get("metrics")
        if not isinstance(metrics, dict):
            return False, f"suite {suite_id!r} has no metrics object"
        values = {key: metrics.get(key) for key in aggregate}
        if not all(_nonnegative_int(value) for value in values.values()):
            return False, f"suite {suite_id!r} has missing or invalid metric counts"
        if values["checks"] == 0:
            return False, f"suite {suite_id!r} executed zero checks"
        if values["checks"] != values["passed"] + values["failed"] + values["warnings"]:
            return False, f"suite {suite_id!r} has inconsistent check counts"
        if suite.get("status") not in {"passed", "warning", "failed", "failed-critical"}:
            return False, f"suite {suite_id!r} has unknown status {suite.get('status')!r}"
        if suite.get("status") != "passed":
            return False, f"required suite {suite_id!r} did not pass"
        if values["failed"] or values["warnings"]:
            return False, f"suite {suite_id!r} reports failed or warning checks"
        for key in aggregate:
            aggregate[key] += values[key]

    metrics = root.get("metrics")
    if not isinstance(metrics, dict) or any(not _nonnegative_int(metrics.get(key)) for key in aggregate):
        return False, "validation root has missing or invalid aggregate metrics"
    if metrics != {**metrics, **aggregate}:
        return False, "validation-root aggregate metrics disagree with suite results"
    if aggregate["checks"] == 0:
        return False, "validation root executed zero checks"
    return True, f"validation passed for run {run_id!r}: {aggregate['checks']} checks across {len(suites)} suites"


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("path", nargs="?", default="results/test-artifacts/validation-root.json")
    parser.add_argument("--expected-run-id", default=os.environ.get("CI_VALIDATION_RUN_ID"))
    parser.add_argument(
        "--required-suite", action="append",
        default=[s for s in os.environ.get("CI_VALIDATION_REQUIRED_SUITES", "").split(",") if s],
    )
    args = parser.parse_args(argv)
    ok, message = validate_root(Path(args.path), set(args.required_suite), args.expected_run_id)
    print(f"CI Gate: {message}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
