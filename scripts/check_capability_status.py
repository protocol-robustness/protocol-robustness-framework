#!/usr/bin/env python3
"""Validate machine-readable capability inventories and their source references."""

import json
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
INVENTORY_DIR = ROOT / "docs" / "status"
ALLOWED_STATUSES = {"implemented", "partial", "missing", "proposed", "out_of_scope"}


def main() -> int:
    errors = []
    inventories = sorted(INVENTORY_DIR.glob("*.json"))
    if not inventories:
        print("No capability inventories found", file=sys.stderr)
        return 1
    domains = set()
    for path in inventories:
        try:
            data = json.loads(path.read_text())
        except (OSError, json.JSONDecodeError) as exc:
            errors.append(f"{path.relative_to(ROOT)}: {exc}")
            continue
        domain = data.get("domain")
        if data.get("schema_version") != 1 or not isinstance(domain, str):
            errors.append(f"{path.relative_to(ROOT)}: expected schema_version 1 and domain")
        elif path.stem != domain:
            errors.append(
                f"{path.relative_to(ROOT)}: filename must match domain {domain!r}"
            )
        elif domain in domains:
            errors.append(f"{path.relative_to(ROOT)}: duplicate domain {domain!r}")
        else:
            domains.add(domain)
        capabilities = data.get("capabilities")
        if not isinstance(capabilities, list) or not capabilities:
            errors.append(f"{path.relative_to(ROOT)}: capabilities must be a non-empty list")
            continue
        ids = set()
        for capability in capabilities:
            cap_id = capability.get("id")
            if not isinstance(cap_id, str) or cap_id in ids:
                errors.append(f"{path.relative_to(ROOT)}: missing or duplicate capability id {cap_id!r}")
            ids.add(cap_id)
            if capability.get("status") not in ALLOWED_STATUSES:
                errors.append(f"{path.relative_to(ROOT)}: invalid status for {cap_id!r}")
            evidence = capability.get("evidence")
            if not isinstance(evidence, list) or not evidence:
                errors.append(f"{path.relative_to(ROOT)}: {cap_id!r} needs evidence references")
                continue
            for ref in evidence:
                rel = ref.get("path")
                target = ROOT / rel if isinstance(rel, str) else ROOT / "__invalid__"
                if not target.is_file():
                    errors.append(f"{path.relative_to(ROOT)}: {cap_id!r} evidence path missing: {rel}")
                    continue
                source = target.read_text(errors="replace")
                contains = ref.get("contains")
                not_contains = ref.get("not_contains")
                if isinstance(contains, str) == isinstance(not_contains, str):
                    errors.append(
                        f"{path.relative_to(ROOT)}: {cap_id!r} evidence must use exactly one of contains or not_contains"
                    )
                elif isinstance(contains, str) and contains not in source:
                    errors.append(f"{path.relative_to(ROOT)}: {cap_id!r} evidence marker missing in {rel}")
                elif isinstance(not_contains, str) and not_contains in source:
                    errors.append(f"{path.relative_to(ROOT)}: {cap_id!r} absence marker found in {rel}")
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"Validated {len(inventories)} capability inventory(s)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
