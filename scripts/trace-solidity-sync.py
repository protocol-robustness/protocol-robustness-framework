#!/usr/bin/env python3
"""
trace-solidity-sync — Synchronise CDRS traces from the Clojure simulation repo
into the sew-protocol Solidity repo.

Usage:
  ./scripts/trace-solidity-sync.py [--sew-repo <path>] [--manifest <path>]
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any


def parse_edn_entries(path: Path) -> list[dict[str, Any]]:
    raw = path.read_text("utf-8")
    entries = []
    i = 0
    while i < len(raw):
        idx = raw.find("{:id", i)
        if idx == -1:
            break
        if idx > 0 and raw[idx - 1] not in " \t\n\r[(":
            i = idx + 4
            continue
        depth = 0
        j = idx
        while j < len(raw):
            if raw[j] == "{":
                depth += 1
            elif raw[j] == "}":
                depth -= 1
                if depth == 0:
                    break
            j += 1
        block = raw[idx : j + 1]
        entry = {}
        for m in re.finditer(r':([\w-]+)\s+"((?:[^"\\]|\\.)*)"', block):
            entry[m.group(1)] = m.group(2)
        if entry and ("source" in entry or "scenario" in entry):
            source_val = entry.get("source") or ""
            if not source_val.endswith(".edn"):
                entries.append(entry)
        i = j + 1
    return entries


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _git_info(repo: Path) -> tuple[str, str, str, bool]:
    """Return (revision, branch, tag, dirty) for Git or JJ workspaces."""
    def run(args: list[str]) -> str:
        try:
            r = subprocess.run(args, cwd=repo, capture_output=True, text=True, timeout=30)
            return r.stdout.strip() if r.returncode == 0 else ""
        except Exception:
            return ""
    jj_status = run(["jj", "status"])
    if jj_status:
        dirty = "Working copy changes:" in jj_status
        revset = "@" if dirty else "@-"
        revision = run(["jj", "log", "--no-graph", "-r", revset, "-T", "commit_id"])
        branch = run(["jj", "log", "--no-graph", "-r", "@-", "-T", "bookmarks"])
        branch = branch or "jj-working-copy"
        tag = ""
    else:
        revision = run(["git", "rev-parse", "HEAD"]) or "unknown"
        branch = run(["git", "branch", "--show-current"]) or "detached"
        tag = run(["git", "describe", "--tags", "--exact-match"]) or ""
        dirty = bool(run(["git", "status", "--porcelain"]))
    return (revision, branch, tag, dirty)


def _update_fixture_hash(manifest_path: Path, entry_id: str, fixture_sha: str) -> None:
    """Update the fixture hash only after an explicitly qualified sync."""
    raw = manifest_path.read_text("utf-8")
    pattern = re.compile(r'(\{:id "' + re.escape(entry_id) + r'"\n)(.*?)(\})', re.S)
    def update(match: re.Match[str]) -> str:
        body = match.group(2)
        if re.search(r':fixture-sha256\s+"[0-9a-f]{64}"', body):
            body = re.sub(r':fixture-sha256\s+"[0-9a-f]{64}"',
                          f':fixture-sha256 "{fixture_sha}"', body, count=1)
        else:
            body = re.sub(r'(:source-sha256\s+"[0-9a-f]{64}")',
                          r'\1\n   :fixture-sha256 "' + fixture_sha + '"', body, count=1)
        return match.group(1) + body + match.group(3)
    updated, count = pattern.subn(update, raw, count=1)
    if count != 1:
        raise ValueError(f"manifest entry not found for {entry_id}")
    manifest_path.write_text(updated, "utf-8")


def _stamp_provenance(path: Path, sew: tuple, model: tuple) -> None:
    """Inject Solidity + model provenance into a JSON trace fixture.

    Authoritative identity is the commit SHA; branch/tag are descriptive only.
    A dirty working tree is surfaced via a '-dirty' suffix and provenance_dirty
    so an uncommitted tree cannot masquerade as validation of a clean commit.
    """
    try:
        data = json.loads(path.read_text("utf-8"))
    except (json.JSONDecodeError, OSError):
        return
    if isinstance(data, dict):
        sew_rev, sew_branch, sew_tag, sew_dirty = sew
        mod_rev, mod_branch, _mod_tag, mod_dirty = model
        data["sew_protocol_revision"] = sew_rev + ("-dirty" if sew_dirty else "")
        data["sew_protocol_branch"] = sew_branch
        data["sew_protocol_tag"] = sew_tag
        data["resolver_sim_revision"] = mod_rev + ("-dirty" if mod_dirty else "")
        data["resolver_sim_branch"] = mod_branch
        data["provenance_dirty"] = bool(sew_dirty or mod_dirty)
        path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", "utf-8")



def main() -> None:
    parser = argparse.ArgumentParser(description="Sync traces to sew-protocol")
    parser.add_argument("--sew-repo", default=None)
    parser.add_argument("--manifest", default="etc/trace-solidity-manifest.edn")
    args = parser.parse_args()

    script_dir = Path(__file__).resolve().parent
    repo_root = script_dir.parent

    manifest_path = (repo_root / args.manifest).resolve()
    if not manifest_path.exists():
        print(f"ERROR: manifest not found at {manifest_path}")
        sys.exit(1)

    raw_manifest = manifest_path.read_text("utf-8")
    m = re.search(r':sew-repo-root\s+"([^"]+)"', raw_manifest)
    default_sew = m.group(1) if m else "../sew-protocol"

    sew_str = args.sew_repo or os.environ.get("SEW_SOLIDITY_PATH") or default_sew
    sew_repo = Path(sew_str).resolve()
    if not sew_repo.is_dir():
        print(f"ERROR: sew-protocol repo not found at {sew_repo}")
        sys.exit(1)

    entries = parse_edn_entries(manifest_path)

    print(f"Clojure repo: {repo_root}")
    print(f"Sew repo:     {sew_repo}")
    print(f"Manifest:     {manifest_path}")
    print(f"Entries:      {len(entries)}")
    print()

    total = len(entries)
    copied = 0
    generated = 0
    failed = 0
    skipped_unqualified = 0
    fixture_hash_updates: list[tuple[str, str]] = []

    sew = _git_info(sew_repo)
    model = _git_info(repo_root)
    print(f"sew-protocol revision: {sew[0]}")
    print(f"sew-protocol branch:   {sew[1]}")
    print(f"sew-protocol tag:      {sew[2] or '(none)'}")
    print(f"resolver-sim revision: {model[0]}")
    qualified_count = sum(1 for entry in entries if entry.get("record-status") == "qualified")
    if qualified_count and (
        sew[3] or model[3]
        or not re.fullmatch(r"[0-9a-f]{40}", sew[0])
        or not re.fullmatch(r"[0-9a-f]{40}", model[0])
    ):
        print("ERROR: qualified trace sync requires clean JJ/Git workspaces pinned to commit SHAs.")
        sys.exit(1)
    if sew[3] or model[3]:
        print("WARNING: dirty working tree detected — provenance will be marked '-dirty'")

    for entry in entries:
        entry_id = entry.get("id", "unknown")
        record_status = entry.get("record-status")
        source = entry.get("source")
        scenario = entry.get("scenario")
        dest = entry.get("destination")

        # Sync is destructive to the Solidity-side record. Historical or
        # otherwise unqualified fixtures must never be replaced by current
        # simulator output through the ordinary sync command.
        if record_status != "qualified":
            print(f"  [SKIP] {entry_id} — record status is {record_status or 'missing'}; qualification required before sync")
            skipped_unqualified += 1
            continue

        if not dest:
            print(f"  [SKIP] {entry_id} — missing :destination")
            continue

        abs_source = (repo_root / source).resolve() if source else None
        abs_dest = (sew_repo / dest).resolve()

        # Generate source trace if needed
        if abs_source and not abs_source.exists() and scenario:
            print(f"  [GEN]  {entry_id}")
            # Extracted scenarios are supplied by the pinned runner package.
            # Pass explicit resource: paths through to the Clojure loader;
            # legacy classpath: entries use the loader's supported scheme.
            if scenario.startswith("classpath:"):
                scenario_arg = "resource:" + scenario[len("classpath:"):]
            elif scenario.startswith("resource:") or scenario.startswith("file:"):
                scenario_arg = scenario
            else:
                abs_scenario = (repo_root / scenario).resolve()
                if not abs_scenario.exists():
                    print(f"  [FAIL] {entry_id} — scenario file not found: {abs_scenario}")
                    failed += 1
                    continue
                scenario_arg = str(abs_scenario)

            abs_source.parent.mkdir(parents=True, exist_ok=True)
            result = subprocess.run(
                ["clojure", "-M:trace-export", scenario_arg, str(abs_source)],
                cwd=repo_root,
                capture_output=True,
                text=True,
                timeout=300,
            )
            if result.returncode != 0:
                print(f"  [FAIL] {entry_id} — trace-export failed")
                print(f"         stderr: {result.stderr.strip()}")
                failed += 1
                continue
            generated += 1
            src_sha = sha256_file(abs_source)
            print(f"    sha256: {src_sha}")

        elif abs_source and not abs_source.exists():
            print(f"  [FAIL] {entry_id} — source not found: {source}")
            failed += 1
            continue

        if not abs_source or not abs_source.exists():
            print(f"  [SKIP] {entry_id} — no source available")
            continue

        source_sha = sha256_file(abs_source)
        expected_source_sha = entry.get("source-sha256")
        if not expected_source_sha or source_sha != expected_source_sha:
            print(f"  [FAIL] {entry_id} — qualified source hash changed; review and qualify the new source before sync")
            failed += 1
            continue

        # Copy to destination
        print(f"  [CP]   {entry_id} → {dest}")
        abs_dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(abs_source, abs_dest)

        # Stamp provenance (solidity + model revisions) so it is clear which exact
        # model↔Solidity comparison this trace's expected behavior is tied to.
        _stamp_provenance(abs_dest, sew, model)

        dst_sha = sha256_file(abs_dest)
        print(f"    source sha256:      {source_sha}")
        print(f"    destination sha256: {dst_sha}")
        fixture_hash_updates.append((entry_id, dst_sha))

        copied += 1

    for entry_id, fixture_sha in fixture_hash_updates:
        try:
            _update_fixture_hash(manifest_path, entry_id, fixture_sha)
        except Exception as e:
            print(f"  [FAIL] manifest fixture hash update for {entry_id}: {e}")
            failed += 1

    print()
    print("=== Summary ===")
    print(f"  Total entries: {total}")
    print(f"  Generated:     {generated}")
    print(f"  Copied:        {copied}")
    print(f"  Unqualified skipped: {skipped_unqualified}")
    print(f"  Failed:        {failed}")

    if failed > 0:
        sys.exit(1)
    if skipped_unqualified > 0:
        print("Sync incomplete: unqualified historical fixtures were preserved.")
        sys.exit(1)
    print("Sync complete.")


if __name__ == "__main__":
    main()
