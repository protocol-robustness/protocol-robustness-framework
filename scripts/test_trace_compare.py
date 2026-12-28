#!/usr/bin/env python3
"""Unit tests for trace_compare structural diff helpers."""

from __future__ import annotations

import os
import json
import subprocess
import tempfile
import unittest
from decimal import Decimal
from pathlib import Path
from unittest.mock import patch

from trace_compare import (
    build_structural_summary,
    compare_documents,
    diff_traces,
    metric_delta,
    replay_scenario,
    structural_diff,
    truncate_value,
)


class TraceCompareTests(unittest.TestCase):
    def test_metric_delta_preserves_fraction_and_marks_absence_unknown(self) -> None:
        from trace_compare import metric_delta

        result = metric_delta({"fraction": (0.15, "ratio"), "missing": (None, None),
                               "units": (4, "usd"), "zero": (0, None)},
                              {"fraction": (0.25, "ratio"), "missing": (100, None),
                               "units": (5, "token"), "zero": (None, None)})
        self.assertEqual(Decimal("0.10"), result["fraction"]["delta"])
        self.assertFalse(result["missing"]["comparable"])
        self.assertIsNone(result["missing"]["delta"])
        self.assertEqual("incompatible-units", result["units"]["reason"])
        self.assertFalse(result["zero"]["comparable"])

    def test_metric_delta_covers_signed_fractional_examples_and_large_integers(self) -> None:
        from trace_compare import metric_delta

        large = 2**80 + 123
        result = metric_delta(
            {"up": (0.15, "ratio"), "down": (0.8, "ratio"),
             "large": (large, "unit")},
            {"up": (0.25, "ratio"), "down": (0.6, "ratio"),
             "large": (large + 7, "unit")},
        )
        self.assertEqual(Decimal("0.10"), result["up"]["delta"])
        self.assertEqual(Decimal("-0.2"), result["down"]["delta"])
        self.assertEqual(7, result["large"]["delta"])
        self.assertEqual(large, result["large"]["baseline"])

    def test_true_zero_is_distinct_from_an_absent_metric(self) -> None:
        zero = metric_delta({"count": (0, "items")}, {"count": (0, "items")})
        absent = metric_delta({"count": (0, "items")}, {})
        self.assertTrue(zero["count"]["comparable"])
        self.assertEqual(0, zero["count"]["delta"])
        self.assertFalse(absent["count"]["comparable"])
        self.assertIsNone(absent["count"]["delta"])
        self.assertEqual("missing-value", absent["count"]["reason"])

    def test_failed_execution_makes_metric_deltas_unavailable(self) -> None:
        summary = compare_documents(
            {"execution-status": "failed", "metrics": {"paid": 2},
             "trace": [{"world": {"paid": 2}}]},
            {"execution-status": "completed", "metrics": {"paid": 3},
             "trace": [{"world": {"paid": 3}}]},
        )
        self.assertEqual("failed", summary["comparison"]["execution_status"])
        self.assertFalse(summary["comparison"]["comparable"])
        self.assertFalse(summary["comparison"]["metrics_comparable"])
        self.assertEqual("incomplete-execution", summary["metric_delta"]["paid"]["reason"])
        self.assertEqual("not-provided", summary["comparison"]["hypothesis_verdict"])
        from trace_compare import to_markdown
        self.assertIn("FAILED", to_markdown(summary))

    def test_missing_completion_metadata_makes_trace_and_metrics_unavailable(self) -> None:
        summary = compare_documents(
            {"metrics": {"paid": 2}, "trace": [{"world": {"paid": 2}}]},
            {"metrics": {"paid": 2}, "trace": [{"world": {"paid": 2}}]},
        )
        self.assertEqual("unavailable", summary["comparison"]["execution_status"])
        self.assertFalse(summary["comparison"]["comparable"])
        self.assertFalse(summary["comparison"]["metrics_comparable"])
        self.assertIsNone(summary["comparison"]["observed_equal"])
        self.assertEqual("incomplete-execution", summary["metric_delta"]["paid"]["reason"])

    def test_scenario_replay_uses_normal_cli_and_persisted_package(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            scenario = root / "scenario.edn"
            scenario.write_text("{}", encoding="utf-8")
            out = root / "comparison" / "baseline.json"

            def fake_cli(argv, *, cwd, check, capture_output, text):
                self.assertIn("-M:test" + (":" + os.environ["PRF_APPLICATION_ALIAS"] if os.environ.get("PRF_APPLICATION_ALIAS") else ""), argv)
                self.assertIn("resolver-sim.cli.main", argv)
                self.assertIn("run-scenario", argv)
                run_root = Path(argv[argv.index("--run-root") + 1])
                scenario_root = run_root / "scenarios" / "sample"
                (run_root / "completion.json").parent.mkdir(parents=True, exist_ok=True)
                (run_root / "completion.json").write_text(
                    json.dumps({"status": "completed", "exit_code": 0, "outcome": "pass"}),
                    encoding="utf-8",
                )
                for rel, value in (
                    ("execution/replay-output.json", {}),
                    ("summaries/trace-summary.json", {"events_processed": 1}),
                    ("summaries/metrics.json", {"metrics": {"paid": 1}}),
                    ("forensic/event-evidence/transition-sample-1.json",
                     {"inputs": {"event/seq": 0, "event/action": "pay"}, "post-state": {"paid": 1}}),
                ):
                    path = scenario_root / rel
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(json.dumps(value), encoding="utf-8")
                return subprocess.CompletedProcess(argv, 0, stdout="", stderr="")

            with patch("trace_compare.subprocess.run", side_effect=fake_cli):
                replay_scenario(scenario, out, cwd=root)

            projected = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual("completed", projected["execution-status"])
            self.assertEqual("pay", projected["trace"][0]["action"])
            self.assertEqual({"paid": 1}, projected["trace"][0]["world"])
            self.assertTrue(projected["complete"])

    def test_failed_cli_execution_is_retained_as_unavailable_comparison_input(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            scenario = root / "scenario.edn"
            scenario.write_text("{}", encoding="utf-8")
            out = root / "comparison" / "failed.json"
            failed = subprocess.CompletedProcess([], 2, stdout="", stderr="execution failed")
            with patch("trace_compare.subprocess.run", return_value=failed):
                replay_scenario(scenario, out, cwd=root)
            projected = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual("failed", projected["execution-status"])
            self.assertFalse(projected["complete"])
            self.assertEqual("execution failed", projected["execution-error"])

    def test_empty_traces_are_not_equal_complete_reproductions(self) -> None:
        summary = build_structural_summary({"trace": []}, {"trace": []})
        self.assertFalse(summary["worlds_identical"])
        self.assertFalse(summary["trace_comparable"])

    def test_structural_diff_detects_map_change(self) -> None:
        only_a, only_b = structural_diff({"a": 1, "b": {"c": 2}}, {"a": 1, "b": {"c": 3}})
        self.assertEqual(only_a, {"b": {"c": 2}})
        self.assertEqual(only_b, {"b": {"c": 3}})

    def test_diff_traces_finds_first_step(self) -> None:
        trace_a = [
            {"action": "create", "world": {"block-time": 1}},
            {"action": "dispute", "world": {"block-time": 2, "x": 1}},
        ]
        trace_b = [
            {"action": "create", "world": {"block-time": 1}},
            {"action": "dispute", "world": {"block-time": 2, "x": 2}},
        ]
        result = diff_traces(trace_a, trace_b)
        self.assertIsNotNone(result)
        self.assertEqual(result["divergence_at"], 1)
        self.assertEqual(result["action"], "dispute")

    def test_diff_traces_length_mismatch(self) -> None:
        result = diff_traces([{"world": {}}], [{"world": {}}, {"world": {}}])
        self.assertIsNotNone(result)
        assert result is not None
        self.assertEqual(result["reason"], "trace-length-mismatch")

    def test_compare_documents_includes_projection_hash(self) -> None:
        base = {
            "outcome": "pass",
            "metrics": {"events": 1},
            "trace": [{"action": "x", "world": {"a": 1}, "projection-hash": "hash-a"}],
        }
        cand = {
            "outcome": "pass",
            "metrics": {"events": 1},
            "trace": [{"action": "x", "world": {"a": 2}, "projection-hash": "hash-b"}],
        }
        summary = compare_documents(base, cand)
        structural = summary["structural_diff"]
        self.assertFalse(structural["projection_hash_match"])
        self.assertFalse(structural["worlds_identical"])
        self.assertEqual(structural["baseline_projection_hash"], "hash-a")
        self.assertIn("projection-hash differs", summary["headline"])

    def test_write_comparison_round_trip(self) -> None:
        from trace_compare import to_markdown, write_comparison_report

        summary = compare_documents({"outcome": "pass", "trace": []}, {"outcome": "fail", "trace": []})
        with tempfile.TemporaryDirectory() as tmp:
            json_path, md_path = write_comparison_report(summary, Path(tmp))
            self.assertTrue(json_path.exists())
            self.assertTrue(md_path.exists())
            md = md_path.read_text(encoding="utf-8")
            self.assertIn("Simulation Regression Report", md)
            parsed = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertIn("structural_diff", parsed)

    def test_truncate_value_limits_depth(self) -> None:
        nested = {"a": {"b": {"c": {"d": {"e": 1}}}}}
        truncated = truncate_value(nested, max_depth=2)
        self.assertEqual(truncated, {"a": {"b": "…"}})


if __name__ == "__main__":
    unittest.main()
