#!/usr/bin/env python3
"""
Compare two simulation replay trace JSON files (baseline vs candidate) and emit:
  - JSON summary (metrics, projection-hash, first structural divergence)
  - Markdown summary (research-shareable)
"""

from __future__ import annotations

import os
import argparse
import json
import subprocess
import tempfile
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any


JsonValue = dict[str, Any] | list[Any] | str | int | float | bool | None


def _metric_number(value: Any) -> int | Decimal | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, (float, Decimal)):
        try:
            number = Decimal(str(value))
            return int(number) if number == number.to_integral_value() else number
        except InvalidOperation:
            return None
    if isinstance(value, str):
        stripped = value.strip()
        try:
            number = Decimal(stripped)
            return int(number) if number == number.to_integral_value() else number
        except InvalidOperation:
            return None
    return None


def _metric_value(value: Any) -> tuple[int | Decimal | None, str | None]:
    if isinstance(value, dict):
        return _metric_number(value.get("value")), value.get("unit")
    return _metric_number(value), None


def extract_metrics(doc: dict[str, Any]) -> dict[str, tuple[int | Decimal | None, str | None]]:
    if isinstance(doc.get("metrics"), dict):
        out: dict[str, tuple[int | Decimal | None, str | None]] = {}
        for key, value in doc["metrics"].items():
            out[key] = _metric_value(value)
        return out
    return {}


def metric_delta(base_m: dict[str, Any], cand_m: dict[str, Any], *, eligible: bool = True) -> dict[str, dict[str, Any]]:
    out: dict[str, dict[str, Any]] = {}
    all_keys = sorted(set(base_m.keys()) | set(cand_m.keys()))
    for k in all_keys:
        left = base_m.get(k)
        right = cand_m.get(k)
        b, bu = left if isinstance(left, tuple) and len(left) == 2 else (left, None)
        c, cu = right if isinstance(right, tuple) and len(right) == 2 else (right, None)
        b = _metric_number(b)
        c = _metric_number(c)
        present = left is not None and right is not None and b is not None and c is not None
        units_match = bu == cu
        comparable = eligible and present and units_match
        delta = c - b if comparable else None
        reason = (None if comparable else
                  "incomplete-execution" if not eligible else
                  "missing-value" if not present else "incompatible-units")
        out[k] = {"baseline": b, "candidate": c, "delta": delta,
                  "baseline_unit": bu, "candidate_unit": cu,
                  "comparable": comparable,
                  "reason": reason}
    return out


def execution_status(doc: dict[str, Any]) -> str:
    """Classify execution evidence without treating absent metadata as failure or success."""
    raw_status = doc.get("execution-status", doc.get("status"))
    status = str(raw_status).lower().lstrip(":") if raw_status is not None else None
    if status in {"failed", "failure", "error"}:
        return "failed"
    if doc.get("complete") is False or status in {"incomplete", "cancelled", "canceled"}:
        return "incomplete"
    if (doc.get("complete") is True
            and status in {"completed", "pass", "passed", "success", "succeeded"}):
        return "completed"
    return "unavailable"


def execution_completed(doc: dict[str, Any]) -> bool:
    return execution_status(doc) == "completed"


def _format_number(value: Any, *, signed: bool = False) -> str:
    if isinstance(value, Decimal):
        return f"{value:+}" if signed else str(value)
    return f"{value:+}" if signed else str(value)


def extract_outcome(doc: dict[str, Any]) -> str:
    return str(doc.get("outcome") or doc.get("purpose") or "unknown")


def extract_events_processed(doc: dict[str, Any]) -> int:
    if "events-processed" in doc:
        return int(doc.get("events-processed", 0) or 0)
    return len(doc.get("events", []) or doc.get("trace", []) or [])


def extract_trace(doc: dict[str, Any]) -> list[dict[str, Any]]:
    trace = doc.get("trace", [])
    return trace if isinstance(trace, list) else []


def extract_projection_hash(doc: dict[str, Any]) -> str | None:
    trace = extract_trace(doc)
    if not trace:
        return None
    last = trace[-1]
    if not isinstance(last, dict):
        return None
    value = last.get("projection-hash")
    return str(value) if value else None


def extract_terminal_entity_count(doc: dict[str, Any]) -> int | None:
    trace = extract_trace(doc)
    if not trace:
        return None
    world = trace[-1].get("world", {}) or {}
    value = world.get("entity_count")
    return int(value) if isinstance(value, int) and not isinstance(value, bool) else None


def world_without_trace(step: dict[str, Any]) -> dict[str, Any]:
    world = step.get("world", {}) or {}
    if not isinstance(world, dict):
        return {}
    return {k: v for k, v in world.items() if k != "trace"}


def structural_diff(left: JsonValue, right: JsonValue) -> tuple[Any | None, Any | None]:
    """Clojure data/diff-style partial diff for maps and lists."""
    if left == right:
        return None, None

    if isinstance(left, dict) and isinstance(right, dict):
        only_left: dict[str, Any] = {}
        only_right: dict[str, Any] = {}
        for key in sorted(set(left) | set(right)):
            if key not in right:
                only_left[key] = left[key]
            elif key not in left:
                only_right[key] = right[key]
            else:
                sub_left, sub_right = structural_diff(left[key], right[key])
                if sub_left is not None:
                    only_left[key] = sub_left
                if sub_right is not None:
                    only_right[key] = sub_right
        return (only_left or None, only_right or None)

    if isinstance(left, list) and isinstance(right, list):
        only_left: list[Any] = []
        only_right: list[Any] = []
        max_len = max(len(left), len(right))
        for idx in range(max_len):
            if idx >= len(left):
                only_right.append(right[idx])
            elif idx >= len(right):
                only_left.append(left[idx])
            else:
                sub_left, sub_right = structural_diff(left[idx], right[idx])
                if sub_left is not None:
                    only_left.append(sub_left)
                if sub_right is not None:
                    only_right.append(sub_right)
        return (only_left or None, only_right or None)

    return left, right


def diff_traces(trace_a: list[dict[str, Any]], trace_b: list[dict[str, Any]]) -> dict[str, Any] | None:
    """Return first step where world states diverge (mirrors resolver-sim.io.diff/diff-traces)."""
    len_a = len(trace_a)
    len_b = len(trace_b)
    min_len = min(len_a, len_b)

    for idx in range(min_len):
        step_a = trace_a[idx]
        step_b = trace_b[idx]
        only_a, only_b = structural_diff(
            world_without_trace(step_a),
            world_without_trace(step_b),
        )
        if only_a or only_b:
            return {
                "divergence_at": idx,
                "action": step_a.get("action"),
                "only_in_baseline": only_a,
                "only_in_candidate": only_b,
            }

    if len_a != len_b:
        return {
            "divergence_at": min_len,
            "reason": "trace-length-mismatch",
            "length_baseline": len_a,
            "length_candidate": len_b,
        }
    return None


def truncate_value(value: Any, *, max_depth: int = 4, max_items: int = 24) -> Any:
    if max_depth <= 0:
        return "…"
    if isinstance(value, dict):
        out: dict[str, Any] = {}
        for idx, (key, item) in enumerate(sorted(value.items(), key=lambda kv: str(kv[0]))):
            if idx >= max_items:
                out["…"] = f"{len(value) - max_items} more keys"
                break
            out[str(key)] = truncate_value(item, max_depth=max_depth - 1, max_items=max_items)
        return out
    if isinstance(value, list):
        out_list = [
            truncate_value(item, max_depth=max_depth - 1, max_items=max_items)
            for item in value[:max_items]
        ]
        if len(value) > max_items:
            out_list.append(f"… {len(value) - max_items} more items")
        return out_list
    return value


def build_structural_summary(base: dict[str, Any], cand: dict[str, Any]) -> dict[str, Any]:
    base_hash = extract_projection_hash(base)
    cand_hash = extract_projection_hash(cand)
    divergence = diff_traces(extract_trace(base), extract_trace(cand))
    truncated = None
    if divergence and ("only_in_baseline" in divergence or "only_in_candidate" in divergence):
        truncated = {
            **{k: v for k, v in divergence.items() if k not in {"only_in_baseline", "only_in_candidate"}},
            "only_in_baseline": truncate_value(divergence.get("only_in_baseline")),
            "only_in_candidate": truncate_value(divergence.get("only_in_candidate")),
        }

    complete_a = bool(extract_trace(base)) and execution_completed(base)
    complete_b = bool(extract_trace(cand)) and execution_completed(cand)
    comparable = complete_a and complete_b
    return {
        "baseline_projection_hash": base_hash,
        "candidate_projection_hash": cand_hash,
        "projection_hash_match": base_hash == cand_hash if base_hash and cand_hash else None,
        "worlds_identical": comparable and divergence is None,
        "trace_comparable": comparable,
        "trace_status": "complete" if comparable else "incomplete",
        "first_divergence": truncated or divergence,
    }


def make_headline(
    delta: dict[str, dict[str, int]],
    base_outcome: str,
    cand_outcome: str,
    structural: dict[str, Any],
) -> str:
    parts: list[str] = []

    if structural.get("projection_hash_match") is False:
        parts.append("projection-hash differs")
    elif structural.get("projection_hash_match") is True:
        parts.append("projection-hash match")

    divergence = structural.get("first_divergence")
    if divergence:
        if divergence.get("reason") == "trace-length-mismatch":
            parts.append(
                "trace length mismatch "
                f"({divergence.get('length_baseline')} vs {divergence.get('length_candidate')})"
            )
        else:
            parts.append(
                f"first world divergence at seq={divergence.get('divergence_at')} "
                f"({divergence.get('action')})"
            )
    elif structural.get("worlds_identical"):
        parts.append("worlds identical")

    non_zero = {k: v["delta"] for k, v in delta.items()
                if v.get("comparable") and v["delta"] != 0}
    sorted_deltas = sorted(non_zero.items(), key=lambda x: abs(x[1]), reverse=True)[:3]
    if sorted_deltas:
        parts.append(", ".join(f"{k} Δ={_format_number(v, signed=True)}" for k, v in sorted_deltas))
    elif not parts:
        parts.append("no metric deltas")

    return f"Candidate ({cand_outcome}) vs baseline ({base_outcome}): {'; '.join(parts)}."


def compare_documents(
    base: dict[str, Any],
    cand: dict[str, Any],
    *,
    baseline_path: str = "",
    candidate_path: str = "",
) -> dict[str, Any]:
    base_m = extract_metrics(base)
    cand_m = extract_metrics(cand)
    base_execution_status = execution_status(base)
    candidate_execution_status = execution_status(cand)
    executions_completed = (base_execution_status == "completed"
                            and candidate_execution_status == "completed")
    overall_execution_status = (
        "failed" if "failed" in {base_execution_status, candidate_execution_status}
        else "incomplete" if "incomplete" in {base_execution_status, candidate_execution_status}
        else "completed" if executions_completed
        else "unavailable")
    deltas = metric_delta(base_m, cand_m, eligible=executions_completed)
    structural = build_structural_summary(base, cand)
    metrics_comparable = bool(deltas) and all(row["comparable"] for row in deltas.values())

    summary = {
        "baseline": {
            "path": baseline_path,
            "outcome": extract_outcome(base),
            "execution_status": base_execution_status,
            "events_processed": extract_events_processed(base),
            "projection_hash": structural["baseline_projection_hash"],
        },
        "candidate": {
            "path": candidate_path,
            "outcome": extract_outcome(cand),
            "execution_status": candidate_execution_status,
            "events_processed": extract_events_processed(cand),
            "projection_hash": structural["candidate_projection_hash"],
        },
        "metric_delta": deltas,
        "terminal_entity_counts": {
            "baseline": extract_terminal_entity_count(base),
            "candidate": extract_terminal_entity_count(cand),
        },
        "structural_diff": structural,
        "comparison": {
            "execution_status": overall_execution_status,
            "comparable": structural["trace_comparable"],
            "observed_equal": structural["worlds_identical"] if structural["trace_comparable"] else None,
            "execution_outcomes_equal": extract_outcome(base) == extract_outcome(cand),
            "metrics_comparable": metrics_comparable,
            "hypothesis_verdict": "not-provided",
        },
    }
    summary["headline"] = make_headline(
        deltas,
        summary["baseline"]["outcome"],
        summary["candidate"]["outcome"],
        structural,
    )
    return summary


def to_markdown(summary: dict[str, Any]) -> str:
    b = summary["baseline"]
    c = summary["candidate"]
    structural = summary.get("structural_diff", {})

    funds_keywords = {"volume", "funds", "held", "fee", "stake", "profit", "slash", "bond"}
    deltas = summary["metric_delta"]
    funds_metrics = {k: v for k, v in deltas.items() if any(kw in k.lower() for kw in funds_keywords)}
    other_metrics = {k: v for k, v in deltas.items() if k not in funds_metrics}

    hash_match = structural.get("projection_hash_match")
    if hash_match is True:
        hash_status = "✅ MATCH"
    elif hash_match is False:
        hash_status = "❌ DIVERGED"
    else:
        hash_status = "⚠️ UNKNOWN"

    divergence = structural.get("first_divergence")
    if divergence is None:
        divergence_status = "✅ none (worlds identical)"
        divergence_detail = "—"
    elif divergence.get("reason") == "trace-length-mismatch":
        divergence_status = "⚠️ trace length mismatch"
        divergence_detail = (
            f"seq {divergence.get('divergence_at')}: "
            f"{divergence.get('length_baseline')} vs {divergence.get('length_candidate')} steps"
        )
    else:
        divergence_status = "❌ world divergence"
        divergence_detail = f"seq {divergence.get('divergence_at')} action `{divergence.get('action')}`"

    lines = [
        "# Simulation Regression Report",
        "",
        f"- Baseline: `{b['path']}`",
        f"- Candidate: `{c['path']}`",
        "",
        "## Summary",
        "",
        summary["headline"],
        "",
        "## Outcome Comparison",
        "",
        "| Dimension | Baseline | Candidate | Status |",
        "|---|---|---|---|",
        f"| **Execution** | {b['execution_status']} | {c['execution_status']} | {'✅ COMPLETED' if summary['comparison']['execution_status'] == 'completed' else '❌ ' + summary['comparison']['execution_status'].upper()} |",
        f"| **Outcome** | {b['outcome']} | {c['outcome']} | {'✅ MATCH' if b['outcome'] == c['outcome'] else '❌ DIVERGED'} |",
        f"| **Events** | {b['events_processed']} | {c['events_processed']} | {'✅ MATCH' if b['events_processed'] == c['events_processed'] else '⚠️ DIFF'} |",
        f"| **Entities** | {summary['terminal_entity_counts']['baseline']} | {summary['terminal_entity_counts']['candidate']} | {'✅ MATCH' if summary['terminal_entity_counts']['baseline'] == summary['terminal_entity_counts']['candidate'] else '⚠️ DIFF'} |",
        f"| **projection-hash** | {b.get('projection_hash') or '—'} | {c.get('projection_hash') or '—'} | {hash_status} |",
        f"| **First divergence** | {divergence_detail} | | {divergence_status} |",
    ]

    if divergence and divergence.get("only_in_baseline") is not None:
        lines += [
            "",
            "### Divergence (baseline-only fields)",
            "",
            "```json",
            json.dumps(divergence.get("only_in_baseline"), indent=2, sort_keys=True),
            "```",
        ]
    if divergence and divergence.get("only_in_candidate") is not None:
        lines += [
            "",
            "### Divergence (candidate-only fields)",
            "",
            "```json",
            json.dumps(divergence.get("only_in_candidate"), indent=2, sort_keys=True),
            "```",
        ]

    if funds_metrics:
        lines += [
            "",
            "## 💰 Funds & Economic Usage",
            "",
            "| Economic Metric | Baseline | Candidate | Δ |",
            "|---|---:|---:|---:|",
        ]
        for k, row in sorted(funds_metrics.items()):
            delta = _format_number(row["delta"], signed=True) if row["comparable"] else "not comparable"
            lines.append(f"| {k} | {_format_number(row['baseline'])} | {_format_number(row['candidate'])} | {delta} |")

    lines += [
        "",
        "## 📊 Other Lifecycle Metrics",
        "",
        "| Metric | Baseline | Candidate | Δ |",
        "|---|---:|---:|---:|",
    ]
    for k, row in sorted(other_metrics.items()):
        delta = _format_number(row["delta"], signed=True) if row["comparable"] else "not comparable"
        lines.append(f"| {k} | {_format_number(row['baseline'])} | {_format_number(row['candidate'])} | {delta} |")

    return "\n".join(lines)


def load_json(path: Path) -> dict[str, Any]:
    with path.open("r", encoding="utf-8") as f:
        return json.load(f, parse_float=Decimal)


def repo_root() -> Path:
    return Path(__file__).resolve().parents[1]


def replay_scenario(trace_path: Path, out_path: Path, *, cwd: Path | None = None) -> None:
    """Run a scenario through the normal CLI and project its persisted package."""
    root = cwd or repo_root()
    out_path.parent.mkdir(parents=True, exist_ok=True)
    run_root = Path(tempfile.mkdtemp(prefix=f"{out_path.stem}-run-", dir=out_path.parent))
    cli_result = subprocess.run(
        ["clojure", "-M:test" + (":" + os.environ["PRF_APPLICATION_ALIAS"] if os.environ.get("PRF_APPLICATION_ALIAS") else ""), "-m", "resolver-sim.cli.main", "run-scenario",
         str(trace_path.resolve()), "--run-root", str(run_root)],
        cwd=root,
        check=False,
        capture_output=True,
        text=True,
    )
    completion_path = run_root / "completion.json"
    completion = (json.loads(completion_path.read_text(encoding="utf-8"))
                  if completion_path.is_file() else {})
    completed = (cli_result.returncode == 0
                 and completion.get("status") == "completed"
                 and completion.get("exit_code") == 0)
    replay_files = sorted(run_root.glob("scenarios/**/execution/replay-output.json"))
    scenario_root = replay_files[0].parents[1] if len(replay_files) == 1 else None
    trace_summary_path = scenario_root / "summaries/trace-summary.json" if scenario_root else None
    metric_summary_path = scenario_root / "summaries/metrics.json" if scenario_root else None
    trace_summary = (json.loads(trace_summary_path.read_text(encoding="utf-8"))
                     if trace_summary_path and trace_summary_path.is_file() else {})
    metric_summary = (json.loads(metric_summary_path.read_text(encoding="utf-8"))
                      if metric_summary_path and metric_summary_path.is_file() else {})
    evidence_dir = scenario_root / "forensic/event-evidence" if scenario_root else None
    transition_files = sorted(evidence_dir.glob("transition-*.json")) if evidence_dir else []
    transitions = [json.loads(path.read_text(encoding="utf-8")) for path in transition_files]
    transitions.sort(key=lambda item: item.get("inputs", {}).get("event/seq", -1))
    event_count = trace_summary.get("events_processed", len(transitions))
    complete = completed and bool(transitions) and len(transitions) == event_count
    projection = {
        "execution-status": "completed" if completed else "failed",
        "complete": complete,
        "outcome": completion.get("outcome", "unknown"),
        "events-processed": event_count,
        "metrics": metric_summary.get("metrics", {}),
        "trace": [
            {"action": item.get("inputs", {}).get("event/action"),
             "world": item.get("post-state", {})}
            for item in transitions
        ],
        "run-package-root": str(run_root),
    }
    if not completed:
        projection["execution-error"] = (cli_result.stderr.strip()
                                         or cli_result.stdout.strip()
                                         or f"CLI exited with {cli_result.returncode}")
    out_path.write_text(json.dumps(projection, indent=2, default=str), encoding="utf-8")


def write_comparison_report(
    summary: dict[str, Any],
    out_dir: Path,
    *,
    basename: str = "comparison",
) -> tuple[Path, Path]:
    out_dir.mkdir(parents=True, exist_ok=True)
    json_path = out_dir / f"{basename}.json"
    md_path = out_dir / f"{basename}.md"
    json_path.write_text(json.dumps(summary, indent=2, default=str), encoding="utf-8")
    md_path.write_text(to_markdown(summary), encoding="utf-8")
    return json_path, md_path


def main() -> None:
    parser = argparse.ArgumentParser(description="Compare baseline and candidate simulation trace JSON outputs")
    parser.add_argument("--baseline", help="Path to baseline replay JSON")
    parser.add_argument("--candidate", help="Path to candidate replay JSON")
    parser.add_argument("--scenario-a", help="Replay fixture trace A, compare against scenario B")
    parser.add_argument("--scenario-b", help="Replay fixture trace B (requires --scenario-a)")
    parser.add_argument("--out-dir", default="results/trace-compare", help="Output directory")
    parser.add_argument("--basename", default="comparison", help="Output file basename (without extension)")
    args = parser.parse_args()

    out_dir = Path(args.out_dir)
    root = repo_root()

    if args.scenario_a or args.scenario_b:
        if not (args.scenario_a and args.scenario_b):
            parser.error("--scenario-a and --scenario-b must be used together")
        baseline_path = out_dir / "baseline.json"
        candidate_path = out_dir / "candidate.json"
        replay_scenario(Path(args.scenario_a), baseline_path, cwd=root)
        replay_scenario(Path(args.scenario_b), candidate_path, cwd=root)
    elif args.baseline and args.candidate:
        baseline_path = Path(args.baseline)
        candidate_path = Path(args.candidate)
    else:
        parser.error("Provide --baseline/--candidate or --scenario-a/--scenario-b")

    summary = compare_documents(
        load_json(baseline_path),
        load_json(candidate_path),
        baseline_path=str(baseline_path),
        candidate_path=str(candidate_path),
    )
    json_path, md_path = write_comparison_report(summary, out_dir, basename=args.basename)

    print(f"Wrote: {json_path}")
    print(f"Wrote: {md_path}")
    print(summary["headline"])


if __name__ == "__main__":
    main()
