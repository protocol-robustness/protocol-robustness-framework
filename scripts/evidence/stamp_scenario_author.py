#!/usr/bin/env python3
"""Stamp :scenario-author on invariant scenario defs and trace JSON files."""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
AUTHOR = "@grifma"
TRACE_DIR = ROOT / "data" / "fixtures" / "traces"
SCENARIOS_JSON = ROOT / "evaluation" / "scenarios"


def stamp_trace_json(path: Path) -> bool:
    try:
        obj = json.loads(path.read_text())
    except json.JSONDecodeError:
        return False
    if obj.get("scenario-author") == AUTHOR:
        return False
    obj["scenario-author"] = AUTHOR
    path.write_text(json.dumps(obj, indent=2) + "\n")
    return True


def stamp_scenarios_json(path: Path) -> bool:
    try:
        obj = json.loads(path.read_text())
    except json.JSONDecodeError:
        return False
    if not isinstance(obj, dict):
        return False
    changed = False
    if obj.get("scenario-author") != AUTHOR:
        obj["scenario-author"] = AUTHOR
        changed = True
    prov = obj.setdefault("provenance", {})
    if prov.get("author-id") != AUTHOR:
        prov["author-id"] = AUTHOR
        prov.setdefault("author", "Marc Griffiths")
        changed = True
    if changed:
        path.write_text(json.dumps(obj, indent=2) + "\n")
    return changed


def main() -> None:
    # Sew scenario source now lives in the Sew package; this PRF-side helper
    # stamps only local trace and scenario evidence.
    traces = sum(stamp_trace_json(p) for p in TRACE_DIR.rglob("*.trace.json"))
    scenarios = sum(stamp_scenarios_json(p) for p in SCENARIOS_JSON.glob("*.json"))
    print(f"Stamped {traces} traces, {scenarios} scenario JSON files")


if __name__ == "__main__":
    main()
