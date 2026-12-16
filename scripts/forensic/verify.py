#!/usr/bin/env python3
"""Forensic run verification.

Validates a forensic run output directory: checks bundle root integrity,
verifies all referenced files exist, and reports on evidence DAG consistency.

Usage:
    python3 scripts/forensic/verify.py <run-dir>
    python3 scripts/forensic/verify.py ~/prf-runs/2026-06-26T17-30Z-sew-yield-suite
"""

from __future__ import annotations

import base64
import hashlib
import json
import re
import subprocess
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from nacl.signing import VerifyKey
from nacl.exceptions import BadSignatureError

# Bundle root keys excluded from self-referential hash computation
_SIGN_EXCLUDE_KEYS = {"bundle/id", "bundle/hash",
                       "bundle/signature", "bundle/signing-key-id"}

# Ensure project root is on sys.path for sibling module imports
_project_root = Path(__file__).resolve().parent.parent.parent
if str(_project_root) not in sys.path:
    sys.path.insert(0, str(_project_root))


SCHEMA_VERSION = "forensic-verify.v1"

# Ed25519 OID in SPKI format prefix
_ED25519_SPKI_PREFIX = bytes.fromhex("302a300506032b6570032100")

# ── Public key loading ─────────────────────────────────────────────────────


def _load_ed25519_public_key_bytes(path: str | Path) -> bytes:
    """Read an Ed25519 public key file and return the raw 32-byte key.

    Supports three formats:
      - SSH public key  (``ssh-ed25519 AAAA...``)
      - PEM SPKI        (``-----BEGIN PUBLIC KEY-----``)
      - Raw hex         (64 hex characters, no prefix)
    """
    text = Path(path).expanduser().read_text().strip()

    # SSH public key format: "ssh-ed25519 <base64> [comment]"
    if text.startswith("ssh-ed25519") or text.startswith("ssh-ed25519 "):
        parts = text.split()
        if len(parts) < 2:
            raise ValueError("Malformed SSH public key: missing base64 body")
        raw = base64.b64decode(parts[1])
        # SSH wire: 4-byte algo-len, algo, 4-byte key-len, key
        offset = 4 + _ssh_read_len(raw, 0)
        key_len = _ssh_read_len(raw, offset)
        return raw[offset + 4:offset + 4 + key_len]

    # PEM SPKI format (PKCS#8 / SubjectPublicKeyInfo)
    if text.startswith("-----BEGIN"):
        lines = text.splitlines()
        pem_b64 = "".join(
            l for l in lines
            if not l.startswith("-----") and not l.startswith("---")
        )
        der = base64.b64decode(pem_b64)
        # Strip the SPKI prefix to get the raw 32-byte key
        if der.startswith(_ED25519_SPKI_PREFIX):
            return der[len(_ED25519_SPKI_PREFIX):]
        raise ValueError("PEM key is not Ed25519 SPKI format")

    # Raw hex (e.g. for test fixtures)
    if len(text) == 64 and all(c in "0123456789abcdefABCDEF" for c in text):
        return bytes.fromhex(text)

    raise ValueError(
        f"Unsupported public key format at {path} "
        "(expected SSH, PEM, or raw hex)"
    )


def _ssh_read_len(data: bytes, offset: int) -> int:
    return int.from_bytes(data[offset:offset + 4], "big")


def verify_ed25519_native(bundle_hash: str, signature_hex: str,
                          public_key_path: str | Path) -> bool:
    """Verify an Ed25519 signature using native Python (PyNaCl).

    The signed message is the UTF-8 bytes of the bundle hash string,
    matching ``(codecs/str->bytes hash)`` in the Clojure implementation.
    """
    try:
        msg = bundle_hash.encode("utf-8")
        sig = bytes.fromhex(signature_hex)
        pub_bytes = _load_ed25519_public_key_bytes(public_key_path)
        verify_key = VerifyKey(pub_bytes)
        verify_key.verify(msg, sig)
        return True
    except BadSignatureError:
        return False
    except Exception:
        return False


# ── Verification model ─────────────────────────────────────────────────────

@dataclass
class VerifyCheck:
    key: str
    status: str   # "pass" | "fail" | "skip"
    message: str
    severity: str  # "required" | "warning" | "info"

    def to_dict(self) -> dict:
        return {"check/key": self.key,
                "check/status": self.status,
                "check/message": self.message,
                "check/severity": self.severity}


@dataclass
class VerifyReport:
    schema_version: str = SCHEMA_VERSION
    run_dir: str = ""
    status: str = "pass"
    checks: list[dict] = field(default_factory=list)
    summary: dict = field(default_factory=dict)

    def to_dict(self) -> dict:
        return {"verify/schema-version": self.schema_version,
                "verify/run-dir": self.run_dir,
                "verify/status": self.status,
                "verify/checks": self.checks,
                "verify/summary": self.summary}


# ── Required files ─────────────────────────────────────────────────────────

REQUIRED_FILES = [
    "preflight-report.json",
    "source-snapshot.json",
    "environment.json",
    "input-manifest.json",
    "run-overview.json",
    "run-bundle-root.json",
]

OPTIONAL_FILES = [
    "run-request.json",
    "registry-snapshot.json",
    "evidence-policy.edn",
    "run-output.log",
    "run-output.json",
    "results-summary.json",
    "evidence-dag-inventory.json",
    "deps.edn",
    "clojure-bundle-root.json",
]

MECHANISM_DERIVED_FILES = [
    "mechanism-persistence-index.json",
    "mechanism-persistence-summary.json",
    "mechanism-scenario-matrix.json",
]

OPTIONAL_DIRS = [
    "scenarios",
]

REQUIRED_DIRS = [
    "evidence-dag",
    "claims",
    "attestations",
    "anchors",
]


# ── Checks ─────────────────────────────────────────────────────────────────

def check_exists(run_dir: Path, rel_path: str,
                 severity: str = "required") -> VerifyCheck:
    full = run_dir / rel_path
    key = f"file-exists-{rel_path.replace('/', '-')}"
    if full.exists():
        return VerifyCheck(key=key, status="pass",
                           message=f"{rel_path} exists", severity=severity)
    if severity == "info":
        return VerifyCheck(key=key, status="info",
                           message=f"Optional {rel_path} not found at {full}",
                           severity=severity)
    return VerifyCheck(key=key, status="fail",
                       message=f"{rel_path} not found at {full}",
                       severity=severity)


def check_dir_exists(run_dir: Path, rel_path: str) -> VerifyCheck:
    full = run_dir / rel_path
    key = f"dir-exists-{rel_path.replace('/', '-')}"
    if full.exists() and full.is_dir():
        return VerifyCheck(key=key, status="pass",
                           message=f"Directory {rel_path}/ exists",
                           severity="required")
    return VerifyCheck(key=key, status="fail",
                       message=f"Directory {rel_path}/ not found at {full}",
                       severity="required")


def _load_json(path: Path) -> dict | None:
    try:
        return json.loads(path.read_text())
    except Exception:
        return None


def _bundle_root_reference(bundle_root: dict) -> str | None:
    return (bundle_root.get("dag/root-node-hash")
            or bundle_root.get("execution/node-hash")
            or bundle_root.get("execution/content-hash"))


def _detect_dag_cycles(edges: list[dict],
                       node_hashes: set[str]) -> list[list[str]]:
    """Detect cycles in a DAG using DFS.
    Returns a list of cycles, each as a list of hashes forming the cycle."""
    adj: dict[str, list[str]] = {h: [] for h in node_hashes}
    for e in edges:
        if not isinstance(e, dict):
            continue
        p, c = e.get("parent"), e.get("child")
        if isinstance(p, str) and isinstance(c, str) and p in adj and c in adj:
            adj[p].append(c)

    WHITE, GRAY, BLACK = 0, 1, 2
    color = {h: WHITE for h in node_hashes}
    cycles: list[list[str]] = []
    parent: dict[str, str | None] = {h: None for h in node_hashes}

    def dfs(u: str) -> None:
        color[u] = GRAY
        for v in adj.get(u, []):
            if v not in color:
                continue
            if color[v] == GRAY:
                # Found a cycle, reconstruct it
                cycle = [v, u]
                cur = u
                while cur != v and parent.get(cur) is not None:
                    cur = parent[cur]  # type: ignore
                    if cur is not None:
                        cycle.append(cur)
                if cycle and cycle[0] == cycle[-1]:
                    cycles.append(list(reversed(cycle[:-1])))
                else:
                    cycles.append(list(reversed(cycle)))
            elif color[v] == WHITE:
                parent[v] = u
                dfs(v)
        color[u] = BLACK

    for h in node_hashes:
        if color.get(h, WHITE) == WHITE:
            dfs(h)

    return cycles


def _normalize_hash_ref(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    normalized = value.strip()
    if normalized.startswith("sha256:"):
        normalized = normalized[len("sha256:"):]
    return normalized or None


def _validate_evidence_dag_inventory(inventory: dict,
                                     bundle_roots: list[dict],
                                     dag_dir: Path) -> tuple[bool, list[str]]:
    errors: list[str] = []
    if inventory.get("dag/schema-version") != "evidence-dag-inventory.v0":
        errors.append("unsupported or missing evidence DAG inventory schema version")
    for required_key in ("dag/file-hashes", "dag/nodes", "dag/edges"):
        if required_key not in inventory:
            errors.append(f"inventory is missing required field {required_key}")
    nodes = inventory.get("dag/nodes", [])
    edges = inventory.get("dag/edges", [])
    file_hashes = inventory.get("dag/file-hashes", [])
    dag_index = inventory.get("dag/index")
    for field_name, value in (("dag/nodes", nodes), ("dag/edges", edges),
                              ("dag/file-hashes", file_hashes)):
        if not isinstance(value, list):
            errors.append(f"inventory {field_name} must be an array")
    if not isinstance(nodes, list):
        nodes = []
    if not isinstance(edges, list):
        edges = []
    if not isinstance(file_hashes, list):
        file_hashes = []
    if dag_index is not None and not isinstance(dag_index, dict):
        errors.append("inventory dag/index must be an object")
        dag_index = None
    if any(not isinstance(node, dict) for node in nodes):
        errors.append("inventory dag/nodes contains a non-object entry")
        nodes = [node for node in nodes if isinstance(node, dict)]
    if any(not isinstance(edge, dict) for edge in edges):
        errors.append("inventory dag/edges contains a non-object entry")
        edges = [edge for edge in edges if isinstance(edge, dict)]
    parseable_nodes = [n for n in nodes if not n.get("parse-error")]
    node_hashes: set[str] = set()
    for node in parseable_nodes:
        node_hash = node.get("node-hash")
        if not isinstance(node_hash, str) or not re.fullmatch(r"[0-9a-f]{64}", node_hash):
            errors.append(f"invalid canonical node identity: {node_hash!r}")
        else:
            node_hashes.add(node_hash)

    if inventory.get("dag/semantic-status") == "inventory-only" and dag_file_count > 0:
        errors.append("evidence-dag inventory did not semantically parse any EDN nodes")

    disk_files = {
        path.name: path for path in dag_dir.iterdir()
        if path.is_file() and path.suffix.lower() in {".json", ".edn"}
    }
    inventory_names = [entry.get("name") for entry in file_hashes
                       if isinstance(entry, dict)]
    if len(inventory_names) != len(file_hashes):
        errors.append("one or more evidence-dag file-hash entries are malformed")
    safe_inventory_names = [name for name in inventory_names if isinstance(name, str)]
    if len(safe_inventory_names) != len(inventory_names):
        errors.append("one or more evidence-dag inventory file names are not strings")
    if len(safe_inventory_names) != len(set(safe_inventory_names)):
        errors.append("evidence-dag inventory contains duplicate file names")
    if set(safe_inventory_names) != set(disk_files):
        errors.append(
            "inventory evidence files do not match disk: "
            f"inventory={sorted(safe_inventory_names)} "
            f"disk={sorted(disk_files)}")
    for entry in file_hashes:
        if not isinstance(entry, dict):
            continue
        name = entry.get("name")
        if not isinstance(name, str) or Path(name).name != name or name not in disk_files:
            errors.append(f"invalid or unresolved evidence-dag file reference: {name!r}")
            continue
        path = disk_files[name]
        content = path.read_bytes()
        actual_hash = hashlib.sha256(content).hexdigest()
        if entry.get("sha256") != actual_hash:
            errors.append(f"evidence-dag file hash mismatch: {name}")
        if entry.get("bytes") != len(content):
            errors.append(f"evidence-dag file size mismatch: {name}")

    listed_hashes = [n.get("node-hash") for n in parseable_nodes
                     if isinstance(n.get("node-hash"), str)]
    duplicate_hashes = sorted({h for h in listed_hashes if listed_hashes.count(h) > 1})
    if duplicate_hashes:
        errors.append(f"duplicate node hashes found: {duplicate_hashes}")

    parsed_names_list = [n.get("file") for n in nodes if n.get("file")]
    if any(not isinstance(name, str) for name in parsed_names_list):
        errors.append("one or more evidence-dag node file references are not strings")
    parsed_names = {name for name in parsed_names_list if isinstance(name, str)}
    if len(parsed_names) != len(nodes):
        errors.append("one or more evidence-dag nodes are missing file names")
    edn_names = {path.name for path in dag_dir.iterdir()
                  if path.is_file() and path.suffix.lower() == ".edn"}
    if parsed_names != edn_names:
        errors.append("inventory node coverage does not match evidence-dag EDN files")

    parse_errors = [n for n in nodes if n.get("parse-error")]
    if parse_errors:
        errors.append(f"{len(parse_errors)} evidence-dag file(s) failed to parse")

    # Cycle detection via DFS
    if node_hashes:
        cycles = _detect_dag_cycles(edges, node_hashes)
        if cycles:
            cycle_descs = [" -> ".join(c[:5]) + ("..." if len(c) > 5 else "")
                           for c in cycles[:5]]
            errors.append(f"evidence DAG contains {len(cycles)} cycle(s): {cycle_descs}")

    unresolved_parents: set[str] = set()
    raw_edge_pairs = [(_normalize_hash_ref(e.get("parent")),
                       _normalize_hash_ref(e.get("child"))) for e in edges]
    if any(parent is None or child is None for parent, child in raw_edge_pairs):
        errors.append("one or more evidence DAG edges have invalid endpoints")
    edge_pairs = {(parent, child) for parent, child in raw_edge_pairs
                  if parent is not None and child is not None}
    if len(edge_pairs) != len(raw_edge_pairs):
        errors.append("evidence DAG inventory contains duplicate edges")
    edge_count = 0
    for node in parseable_nodes:
        child = node.get("node-hash")
        parent_values = node.get("parent-hashes", [])
        if not isinstance(parent_values, list):
            errors.append(f"node {child} parent-hashes must be an array")
            parent_values = []
        parents = [_normalize_hash_ref(p) for p in parent_values]
        if any(parent is None for parent in parents):
            errors.append(f"node {child} contains an invalid parent reference")
        safe_parents = [parent for parent in parents if parent is not None]
        if len(safe_parents) != len(set(safe_parents)):
            errors.append(f"node {child} contains duplicate parent references")
        edge_count += len(parents)
        for parent in parents:
            if parent is None:
                continue
            if parent not in node_hashes:
                unresolved_parents.add(parent)
            if (parent, child) not in edge_pairs:
                errors.append(f"missing DAG edge {parent} -> {child}")

    if unresolved_parents:
        errors.append(f"unresolved parent hashes: {sorted(unresolved_parents)}")

    if len(edge_pairs) != edge_count:
        errors.append(f"edge count mismatch: inventory={len(edge_pairs)} expected={edge_count}")

    root_refs = [ref for ref in (_normalize_hash_ref(_bundle_root_reference(root))
                                 for root in bundle_roots) if ref]
    if root_refs:
        unresolved_roots = [ref for ref in root_refs if ref not in node_hashes]
        if unresolved_roots:
            errors.append("bundle root references do not resolve to evidence-dag nodes: "
                          + ", ".join(unresolved_roots))
    elif parseable_nodes:
            errors.append("bundle root does not include a DAG root reference")

    # Validate dag/index if present
    if dag_index is not None:
        idx_summary = dag_index.get("dag-index/summary", {})
        if not isinstance(idx_summary, dict):
            errors.append("dag/index summary must be an object")
            idx_summary = {}
        idx_node_count = idx_summary.get("node-count", 0)
        if idx_node_count != len(parseable_nodes):
            errors.append(f"dag/index node count mismatch: index={idx_node_count} parsed={len(parseable_nodes)}")
        idx_roots = dag_index.get("dag-index/roots", [])
        if parseable_nodes and not idx_roots:
            errors.append("dag/index reports no roots but parsed nodes exist")
        idx_orphans = idx_summary.get("orphan-count", 0)
        if idx_orphans > 0:
            errors.append(f"dag/index reports {idx_orphans} orphan node(s) with unresolved parents")

    return (not errors, errors)


def _verify_canonical_dag_nodes(
        inventory: dict, dag_dir: Path) -> tuple[bool | None, str]:
    """Use PRF's existing canonical evidence-node verifier when available.

    ``None`` means verification could not be performed in this environment;
    it is a disclosed limitation, not a successful identity check.
    """
    nodes = inventory.get("dag/nodes", [])
    edn_nodes = [node for node in nodes
                 if isinstance(node, dict)
                 and isinstance(node.get("file"), str)
                 and node["file"].endswith(".edn")]
    if not edn_nodes:
        return True, "No EDN evidence nodes require canonical identity verification"

    paths = [str((dag_dir / node["file"]).resolve()) for node in edn_nodes]
    code = """\
(require '[clojure.edn :as edn]
         '[clojure.data.json :as json]
         '[resolver-sim.evidence.node :as evidence-node])
(let [paths PATH_VECTOR
      nodes (mapv #(edn/read-string (slurp %)) paths)
      report (evidence-node/validate-node-dag nodes)]
  (println (json/write-str
            {:valid? (:valid? report)
             :errors (mapv pr-str (:errors report))
             :nodes (mapv (fn [path node]
                            {:file (.getName (java.io.File. path))
                             :node-hash (:node-hash node)
                             :parent-hashes (mapv str (:parent-hashes node))})
                          paths nodes)})))
"""
    code = code.replace("PATH_VECTOR", json.dumps(paths))
    try:
        proc = subprocess.run(
            ["clojure", "-M:with-sew", "-e", code],
            cwd=_project_root, capture_output=True, text=True, timeout=120)
    except FileNotFoundError:
        return None, "Clojure CLI is unavailable; canonical evidence-node identities were not verified"
    except Exception as exc:
        return None, f"Canonical evidence-node verification could not run: {exc}"
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip().splitlines()
        return None, "Canonical evidence-node verification could not run: " + (
            detail[-1][:240] if detail else f"exit {proc.returncode}")
    try:
        report = json.loads(proc.stdout.strip().splitlines()[-1])
    except Exception as exc:
        return None, f"Canonical evidence-node verifier returned invalid JSON: {exc}"

    inventory_by_file = {node["file"]: node for node in edn_nodes}
    returned_nodes = report.get("nodes", [])
    if {node.get("file") for node in returned_nodes} != set(inventory_by_file):
        return False, "Canonical verifier node coverage differs from the evidence inventory"
    for actual in returned_nodes:
        expected = inventory_by_file[actual["file"]]
        if (actual.get("node-hash") != expected.get("node-hash")
                or actual.get("parent-hashes", []) != expected.get("parent-hashes", [])):
            return False, f"Evidence inventory node metadata mismatch: {actual['file']}"
    if report.get("valid?") is not True:
        errors = report.get("errors", [])
        return False, "Canonical evidence-node validation failed: " + "; ".join(map(str, errors))
    return True, f"Canonical identities and DAG structure verified for {len(returned_nodes)} EDN node(s)"


def _canonical_json_bytes(data: dict, exclude_keys: list[str]) -> bytes:
    return json.dumps(
        {k: v for k, v in data.items() if k not in exclude_keys},
        indent=2, default=str, sort_keys=True).encode("utf-8")


def check_bundle_root_hash(run_dir: Path) -> VerifyCheck:
    """Recompute bundle root self-referential hash from canonical fields."""
    path = run_dir / "run-bundle-root.json"
    data = _load_json(path)
    if not data:
        return VerifyCheck(key="bundle-root-hash", status="fail",
                           message="Cannot verify hash: bundle root not parseable",
                           severity="required")
    recorded = data.get("bundle/hash") or data.get("bundle/id")
    if not recorded:
        return VerifyCheck(key="bundle-root-hash", status="fail",
                           message="Bundle root has no bundle/hash or bundle/id",
                           severity="required")
    expected = hashlib.sha256(
        _canonical_json_bytes(data, list(_SIGN_EXCLUDE_KEYS))).hexdigest()
    if recorded == expected:
        return VerifyCheck(key="bundle-root-hash", status="pass",
                           message=f"Bundle root hash matches ({recorded[:16]}...)",
                           severity="required")
    return VerifyCheck(key="bundle-root-hash", status="fail",
                       message=f"Bundle root hash MISMATCH: recorded={recorded[:16]}... expected={expected[:16]}...",
                       severity="required")


def _native_or_fallback(bundle_hash: str, sig: str,
                        pk_path: Path, kid: str | None) -> tuple[bool, str]:
    """Verify Ed25519 signature using native Python, with Clojure comparison.

    Native verification handles SSH, PEM, and raw-hex public key formats.
    Clojure verification handles SSH and PEM only.  When native succeeds
    and Clojure is available, the result is cross-checked.  Disagreement
    (one says valid, the other invalid) is reported as a failure because
    it indicates an implementation or encoding mismatch.

    Returns (valid, detail_message).
    """
    native_ok = verify_ed25519_native(bundle_hash, sig, pk_path)

    clojure_ok: bool | None = None
    clojure_error: str | None = None
    try:
        clj_code = (
            f"(require '[resolver-sim.benchmark.signing :as s]) "
            f"(println (s/verify-signature \"{bundle_hash}\" \"{sig}\" "
            f"\"{pk_path}\"))")
        r = subprocess.run(
            ["clojure", "-M:with-sew", "-e", clj_code],
            capture_output=True, text=True, timeout=60)
        stdout_clean = r.stdout.strip()
        if stdout_clean == "true":
            clojure_ok = True
        elif stdout_clean == "false":
            clojure_ok = False
        else:
            # Clojure crashed or produced unexpected output
            clojure_ok = None
            clojure_error = (r.stderr or stdout_clean)[:200]
    except FileNotFoundError:
        clojure_ok = None  # Clojure CLI not installed
    except Exception as e:
        clojure_ok = None
        clojure_error = str(e)[:200]

    key_label = kid or str(pk_path)

    # Native-only (no Clojure available)
    if clojure_ok is None:
        if native_ok:
            return (True, f"Ed25519 signature valid (native Python, key: {key_label})")
        return (False, f"Ed25519 signature INVALID (native Python, key: {key_label})")

    # Both ran — check for agreement
    if native_ok and clojure_ok:
        return (True, f"Ed25519 signature valid (native + Clojure agree, key: {key_label})")
    if not native_ok and not clojure_ok:
        return (False, f"Ed25519 signature INVALID (native + Clojure agree, key: {key_label})")
    if native_ok and not clojure_ok:
        note = f" (Clojure error: {clojure_error})" if clojure_error else ""
        return (False, f"CLOJURE DISAGREES with native verification{note} (key: {key_label})")
    # not native_ok and clojure_ok
    note = " (key format may be unsupported by native parser)" if clojure_error is None else ""
    return (False, f"NATIVE DISAGREES with Clojure verification{note} (key: {key_label})")


def check_bundle_signature(run_dir: Path,
                           public_key_path: str | None = None) -> VerifyCheck:
    """Verify Ed25519 signature on bundle root hash.

    Uses native Python (PyNaCl) Ed25519 verification by default.  When the
    Clojure runtime is available the result is cross-checked and a warning
    is emitted on disagreement.  Requires ``--public-key`` to verify;
    without it the check is skipped with informational status.
    """
    path = run_dir / "run-bundle-root.json"
    data = _load_json(path)
    if not data:
        return VerifyCheck(key="bundle-signature", status="skip",
                            message="Cannot verify signature: bundle root not parseable",
                            severity="warning")

    sig = data.get("bundle/signature")
    kid = data.get("bundle/signing-key-id")
    bundle_hash = data.get("bundle/hash")

    if not sig or not bundle_hash:
        return VerifyCheck(key="bundle-signature", status="info",
                            message="Bundle is not signed (no signature field)",
                            severity="info")

    if not public_key_path:
        return VerifyCheck(key="bundle-signature", status="info",
                            message=f"Bundle signed with key '{kid}' but no --public-key provided to verify",
                            severity="info")

    pk_path = Path(public_key_path).expanduser()
    if not pk_path.exists():
        return VerifyCheck(key="bundle-signature", status="fail",
                            message=f"Public key not found at {pk_path}",
                            severity="required")

    valid, detail = _native_or_fallback(bundle_hash, sig, pk_path, kid)
    status = "pass" if valid else "fail"
    severity = "warning" if valid else "required"
    return VerifyCheck(key="bundle-signature", status=status,
                        message=detail, severity=severity)


def check_results_summary(run_dir: Path) -> VerifyCheck:
    """Validate results-summary.json if present."""
    path = run_dir / "results-summary.json"
    if not path.exists():
        return VerifyCheck(key="results-summary", status="info",
                           message="No results-summary.json (not produced by older runs)",
                           severity="info")
    data = _load_json(path)
    if not data:
        return VerifyCheck(key="results-summary", status="fail",
                           message="results-summary.json is not valid JSON",
                           severity="warning")
    status = data.get("results/status", "unknown")
    suite_key = data.get("results/suite-key", "unknown")
    return VerifyCheck(key="results-summary", status="pass",
                       message=f"Status: {status}, suite: {suite_key}",
                       severity="info")


def check_mechanism_persistence_artifacts(run_dir: Path) -> VerifyCheck:
    """Report presence and schema versions for derived mechanism artifacts."""
    present = []
    for fname in MECHANISM_DERIVED_FILES:
        path = run_dir / fname
        if not path.exists():
            continue
        data = _load_json(path)
        sv = data.get("schema-version") if isinstance(data, dict) else None
        present.append(f"{fname} ({sv or 'unparseable'})")
    if not present:
        return VerifyCheck(
            key="mechanism-persistence-artifacts",
            status="info",
            message="No mechanism persistence artifacts present (optional derived output)",
            severity="info",
        )
    return VerifyCheck(
        key="mechanism-persistence-artifacts",
        status="info",
        message="Mechanism persistence artifacts present: " + ", ".join(present),
        severity="info",
    )


def check_overview_hash(run_dir: Path) -> VerifyCheck:
    """Recompute overview self-referential hash from canonical fields."""
    path = run_dir / "run-overview.json"
    data = _load_json(path)
    if not data:
        return VerifyCheck(key="overview-hash", status="fail",
                           message="Cannot verify hash: overview not parseable",
                           severity="required")
    recorded = data.get("overview/hash")
    if not recorded:
        return VerifyCheck(key="overview-hash", status="fail",
                           message="Run overview has no overview/hash field",
                           severity="required")
    expected = hashlib.sha256(
        _canonical_json_bytes(data, ["overview/hash"])).hexdigest()
    if recorded == expected:
        return VerifyCheck(key="overview-hash", status="pass",
                           message=f"Overview hash matches ({recorded[:16]}...)",
                           severity="required")
    return VerifyCheck(key="overview-hash", status="fail",
                       message=f"Overview hash MISMATCH: recorded={recorded[:16]}... expected={expected[:16]}...",
                       severity="required")


def check_bundle_root_valid(run_dir: Path) -> VerifyCheck:
    path = run_dir / "run-bundle-root.json"
    if not path.exists():
        return VerifyCheck(key="bundle-root-valid", status="fail",
                           message="run-bundle-root.json not found",
                           severity="required")
    try:
        data = json.loads(path.read_text())
        required_keys = ["bundle/schema-version", "bundle/id",
                         "overview/hash", "preflight"]
        missing = [k for k in required_keys if k not in data]
        if missing:
            return VerifyCheck(key="bundle-root-valid", status="fail",
                               message=f"Bundle root missing keys: {missing}",
                               severity="required")
        if data.get("bundle/schema-version") != "bundle-root.v1":
            return VerifyCheck(key="bundle-root-valid", status="fail",
                               message="Bundle root has wrong schema version",
                               severity="required")
        return VerifyCheck(key="bundle-root-valid", status="pass",
                           message=f"Bundle root valid (id: {data.get('bundle/id', '?')})",
                           severity="required")
    except Exception as e:
        return VerifyCheck(key="bundle-root-valid", status="fail",
                           message=f"Bundle root parse error: {e}",
                           severity="required")


def check_overview_valid(run_dir: Path) -> VerifyCheck:
    path = run_dir / "run-overview.json"
    if not path.exists():
        return VerifyCheck(key="overview-valid", status="fail",
                           message="run-overview.json not found",
                           severity="required")
    try:
        data = json.loads(path.read_text())
        required = ["run-id", "status", "exit-code"]
        missing = [k for k in required if k not in data]
        if missing:
            return VerifyCheck(key="overview-valid", status="fail",
                               message=f"Run overview missing keys: {missing}",
                               severity="required")
        return VerifyCheck(key="overview-valid", status="pass",
                           message=f"Run overview valid (id: {data.get('run-id', '?')})",
                           severity="required")
    except Exception as e:
        return VerifyCheck(key="overview-valid", status="fail",
                           message=f"Run overview parse error: {e}",
                           severity="required")


def check_preflight_valid(run_dir: Path) -> VerifyCheck:
    path = run_dir / "preflight-report.json"
    if not path.exists():
        return VerifyCheck(key="preflight-valid", status="fail",
                           message="preflight-report.json not found",
                           severity="required")
    try:
        data = json.loads(path.read_text())
        status = data.get("preflight/status", "unknown")
        if status in ("pass", "pass-with-warnings"):
            return VerifyCheck(key="preflight-valid", status="pass",
                               message=f"Preflight status: {status}",
                               severity="required")
        return VerifyCheck(key="preflight-valid", status="fail",
                           message=f"Preflight status: {status}",
                           severity="required")
    except Exception as e:
        return VerifyCheck(key="preflight-valid", status="fail",
                           message=f"Preflight parse error: {e}",
                           severity="required")


ALLOWED_CLAIM_STATUSES = frozenset({":pass", ":fail", ":inconclusive", ":not-evaluated",
                                     "pass", "fail", "inconclusive", "not-evaluated"})
ALLOWED_CLAIM_RESULTS = frozenset({":verified", ":reproduced", ":certified", ":approved", ":rejected",
                                    "verified", "reproduced", "certified", "approved", "rejected"})


def _sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _canonical_json(data: dict, exclude: list[str]) -> bytes:
    return json.dumps(
        {k: v for k, v in data.items() if k not in exclude},
        indent=2, default=str, sort_keys=True).encode("utf-8")


def check_dir_has_json(run_dir: Path, rel_dir: str) -> VerifyCheck:
    """Check that a required directory exists and contains at least one .json file."""
    d = run_dir / rel_dir
    key = f"dir-has-files-{rel_dir.replace('/', '-')}"
    if not d.exists() or not d.is_dir():
        return VerifyCheck(key=key, status="fail",
                           message=f"Directory {rel_dir}/ not found",
                           severity="required")
    files = [f for f in d.iterdir() if f.is_file() and f.suffix == ".json"]
    if not files:
        return VerifyCheck(key=key, status="fail",
                           message=f"Directory {rel_dir}/ exists but contains no .json files",
                           severity="required")
    return VerifyCheck(key=key, status="pass",
                       message=f"Directory {rel_dir}/ contains {len(files)} .json file(s)",
                       severity="required")


def check_claim_file(run_dir: Path, fname: str) -> VerifyCheck:
    """Validate a single claim result file: hash integrity, schema version, status."""
    path = run_dir / "claims" / fname
    key = f"claim-valid-{fname}"
    data = _load_json(path)
    if not data:
        return VerifyCheck(key=key, status="fail",
                           message=f"Claim {fname}: not valid JSON",
                           severity="required")
    # Schema version
    sv = data.get("result/schema-version")
    if sv != "forensic-claim-result.v1":
        return VerifyCheck(key=key, status="fail",
                           message=f"Claim {fname}: expected schema-version forensic-claim-result.v1, got {sv}",
                           severity="required")
    # Self-referential hash
    recorded = data.get("result/hash")
    if not recorded:
        return VerifyCheck(key=key, status="fail",
                           message=f"Claim {fname}: missing result/hash",
                           severity="required")
    expected = _sha256_hex(_canonical_json(data, ["result/hash"]))
    if recorded != expected:
        return VerifyCheck(key=key, status="fail",
                           message=f"Claim {fname}: hash MISMATCH (recorded={recorded[:16]}... expected={expected[:16]}...)",
                           severity="required")
    # Status
    status = data.get("result/status")
    if status not in ALLOWED_CLAIM_STATUSES:
        return VerifyCheck(key=key, status="fail",
                           message=f"Claim {fname}: invalid status '{status}'",
                           severity="required")
    return VerifyCheck(key=key, status="pass",
                       message=f"Claim {fname}: valid (status={status}, hash={recorded[:16]}...)",
                       severity="required")


def check_claims_content(run_dir: Path) -> list[VerifyCheck]:
    """Phase C: validate all claim result files in claims/."""
    d = run_dir / "claims"
    if not d.exists() or not d.is_dir():
        return [VerifyCheck(key="claims-content", status="fail",
                            message="claims/ directory not found",
                            severity="required")]
    results = []
    files = sorted([f for f in d.iterdir() if f.is_file() and f.suffix == ".json"])
    if not files:
        return [VerifyCheck(key="claims-content", status="fail",
                            message="claims/ contains no .json files",
                            severity="required")]
    for f in files:
        results.append(check_claim_file(run_dir, f.name))
    return results


def check_attestation_file(run_dir: Path, fname: str) -> VerifyCheck:
    """Validate a single attestation file: hash integrity, schema version, claim-result."""
    path = run_dir / "attestations" / fname
    key = f"attestation-valid-{fname}"
    data = _load_json(path)
    if not data:
        return VerifyCheck(key=key, status="fail",
                           message=f"Attestation {fname}: not valid JSON",
                           severity="required")
    sv = data.get("attestation/schema-version")
    if sv != "forensic-attestation.v1":
        return VerifyCheck(key=key, status="fail",
                           message=f"Attestation {fname}: expected schema-version forensic-attestation.v1, got {sv}",
                           severity="required")
    cr = data.get("attestation/claim-result")
    if cr not in ALLOWED_CLAIM_RESULTS:
        return VerifyCheck(key=key, status="fail",
                           message=f"Attestation {fname}: invalid claim-result '{cr}'",
                           severity="required")
    # Self-referential hash (exclude id, hash, signature)
    recorded = data.get("attestation/hash")
    if not recorded:
        return VerifyCheck(key=key, status="fail",
                           message=f"Attestation {fname}: missing attestation/hash",
                           severity="required")
    expected = _sha256_hex(_canonical_json(data, ["attestation/id", "attestation/hash",
                                                   "attestation/signature"]))
    if recorded != expected:
        return VerifyCheck(key=key, status="fail",
                           message=f"Attestation {fname}: hash MISMATCH (recorded={recorded[:16]}... expected={expected[:16]}...)",
                           severity="required")
    return VerifyCheck(key=key, status="pass",
                       message=f"Attestation {fname}: valid (result={cr}, hash={recorded[:16]}...)",
                       severity="required")


def check_attestations_content(run_dir: Path) -> list[VerifyCheck]:
    """Phase C: validate all attestation files in attestations/."""
    d = run_dir / "attestations"
    if not d.exists() or not d.is_dir():
        return [VerifyCheck(key="attestations-content", status="fail",
                            message="attestations/ directory not found",
                            severity="required")]
    results = []
    files = sorted([f for f in d.iterdir() if f.is_file() and f.suffix == ".json"])
    if not files:
        return [VerifyCheck(key="attestations-content", status="fail",
                            message="attestations/ contains no .json files",
                            severity="required")]
    for f in files:
        results.append(check_attestation_file(run_dir, f.name))
    return results


def check_evidence_dag(run_dir: Path) -> VerifyCheck:
    dag_dir = run_dir / "evidence-dag"
    if not dag_dir.exists():
        return VerifyCheck(key="evidence-dag-present", status="fail",
                           message="evidence-dag/ directory not found",
                           severity="required")
    files = [f for f in dag_dir.iterdir() if f.is_file()]
    evidence_files = [f for f in files if f.suffix.lower() in {".json", ".edn"}]
    inventory_path = run_dir / "evidence-dag-inventory.json"
    inventory = _load_json(inventory_path) if inventory_path.exists() else None
    if inventory_path.exists() and not isinstance(inventory, dict):
        return VerifyCheck(key="evidence-dag-present", status="fail",
                           message="evidence-dag-inventory.json must contain a JSON object",
                           severity="required")
    bundle_root = _load_json(run_dir / "run-bundle-root.json")
    clojure_bundle_root = _load_json(run_dir / "clojure-bundle-root.json")
    if not isinstance(bundle_root, dict):
        bundle_root = None
    if not isinstance(clojure_bundle_root, dict):
        clojure_bundle_root = None
    bundle_root_ref = _bundle_root_reference(clojure_bundle_root or bundle_root or {})
    bundle_roots = [root for root in [clojure_bundle_root, bundle_root] if root]

    if inventory_path.exists():
        inventory_hash = hashlib.sha256(inventory_path.read_bytes()).hexdigest()
        committed_inventory_hashes = [root.get("evidence-dag/hash")
                                      for root in bundle_roots
                                      if root.get("evidence-dag/hash")]
        ok, errors = _validate_evidence_dag_inventory(inventory,
                                                      bundle_roots,
                                                      dag_dir)
        if not ok:
            return VerifyCheck(
                key="evidence-dag-present",
                status="fail",
                message="; ".join(errors),
                severity="required")
        if committed_inventory_hashes and any(
                value != inventory_hash for value in committed_inventory_hashes):
            return VerifyCheck(
                key="evidence-dag-present", status="fail",
                message="evidence-dag-inventory.json does not match the committed evidence-dag/hash",
                severity="required")
        identities_valid, identity_message = _verify_canonical_dag_nodes(inventory, dag_dir)
        if identities_valid is False:
            return VerifyCheck(
                key="evidence-dag-node-identities", status="fail",
                message=identity_message, severity="required")
        if identities_valid is None:
            binding_note = (" Bundle root inventory binding is also unverified."
                            if not committed_inventory_hashes else "")
            return VerifyCheck(
                key="evidence-dag-node-identities", status="warning",
                message=identity_message + binding_note, severity="warning")
        if not committed_inventory_hashes:
            return VerifyCheck(
                key="evidence-dag-present", status="warning",
                message=("Legacy bundle inventory files match disk, but its bundle root "
                         "does not commit to the inventory hash; inventory authenticity is unverified"),
                severity="warning")
        if ok:
            ref_msg = f", root={bundle_root_ref[:16]}..." if bundle_root_ref else ""
            return VerifyCheck(
                key="evidence-dag-present",
                status="pass",
                message=(f"evidence-dag/ contains {len(files)} file(s); "
                         f"parsed {len(inventory.get('dag/nodes', []))} node(s); "
                         f"{identity_message}{ref_msg}"),
                severity="required")
        return VerifyCheck(
            key="evidence-dag-present",
            status="fail",
            message="; ".join(errors),
            severity="required")

    # Older runs may not have the inventory file yet. Report their missing
    # inventory as an explicit limitation rather than an authenticated pass.
    root_declares_inventory = any(root.get("evidence-dag/hash") for root in bundle_roots)
    if root_declares_inventory:
        return VerifyCheck(key="evidence-dag-present", status="fail",
                           message="Bundle root commits an evidence DAG inventory that is missing",
                           severity="required")
    if not evidence_files:
        return VerifyCheck(key="evidence-dag-present", status="info",
                           message=f"evidence-dag/ contains {len(files)} file(s)",
                           severity="info")
    return VerifyCheck(key="evidence-dag-present", status="warning",
                       message=("Legacy evidence DAG has no authenticated inventory; "
                                "file completeness and content identities are unverified"),
                       severity="warning")


def check_anchor_content(run_dir: Path) -> VerifyCheck:
    """Validate anchor-cursor.json and associated TSA artifacts."""
    path = run_dir / "anchors" / "anchor-cursor.json"
    key = "anchor-valid"
    if not path.exists():
        return VerifyCheck(key=key, status="info",
                           message="No anchor-cursor.json (pre-Phase C bundles)",
                           severity="info")
    data = _load_json(path)
    if not data:
        return VerifyCheck(key=key, status="fail",
                           message="anchor-cursor.json is not valid JSON",
                           severity="warning")
    atype = data.get("anchor/type", "?")
    sv = data.get("anchor/schema-version")
    if sv != "anchor-cursor.v1":
        return VerifyCheck(key=key, status="warning",
                           message=f"anchor-cursor.json: unexpected schema-version {sv}",
                           severity="warning")
    if atype == "rfc3161":
        tsr_path = run_dir / "anchors" / (data.get("anchor/tsa-token-path", "registry.tsr"))
        tsa_json_path = run_dir / "anchors" / "registry.tsa.json"
        if not tsr_path.exists():
            return VerifyCheck(key=key, status="fail",
                               message=f"anchor type=rfc3161 but TSA token not found at {tsr_path.name}",
                               severity="required")
        if not tsa_json_path.exists():
            return VerifyCheck(key=key, status="pass",
                               message="anchor type=rfc3161 (TSA token present, no metadata file)",
                               severity="info")
        return VerifyCheck(key=key, status="pass",
                           message=f"anchor type=rfc3161, TSA URL: {data.get('anchor/tsa-url', '?')}",
                           severity="info")
    elif atype == "local-proof":
        return VerifyCheck(key=key, status="pass",
                           message="anchor type=local-proof (no external TSA)",
                           severity="info")
    elif atype == "mock":
        return VerifyCheck(key=key, status="info",
                           message="anchor type=mock (placeholder, no timestamp anchoring)",
                           severity="info")
    else:
        return VerifyCheck(key=key, status="info",
                           message=f"anchor type={atype}",
                           severity="info")


def check_no_extra_dirs(run_dir: Path) -> VerifyCheck:
    """Warn about unexpected top-level entries in the run directory."""
    known = set(REQUIRED_FILES + OPTIONAL_FILES + MECHANISM_DERIVED_FILES
                + [d + "/" for d in REQUIRED_DIRS]
                + [d + "/" for d in OPTIONAL_DIRS])
    extra = []
    for entry in run_dir.iterdir():
        name = entry.name + "/" if entry.is_dir() else entry.name
        if name not in known:
            extra.append(entry.name)
    if extra:
        return VerifyCheck(key="no-extra-entries", status="info",
                           message=f"Extra entries in run dir: {extra}",
                           severity="info")
    return VerifyCheck(key="no-extra-entries", status="pass",
                       message="No unexpected entries in run directory",
                       severity="info")


# ── Protocol-semantic validation ────────────────────────────────────────

def check_protocol_semantics(
    run_dir: Path,
    expected_protocol: tuple[str, str] | None = None,
    require_semantics: bool = False,
) -> list[VerifyCheck]:
    """Dispatch protocol-semantic validation based on the bundle's declared
    protocol identity.

    Parameters
    ----------
    expected_protocol :
        ``(id, version)`` the bundle is expected to declare.  When set, the
        bundle's ``:protocol`` descriptor is cross-checked against this
        expectation and a mismatch is a hard failure.
    require_semantics :
        When ``True``, a ``not-verified`` dispatch result is upgraded to a
        hard failure — the bundle was expected to receive semantic
        verification but did not.
    """
    from scripts.forensic.validate import validate_protocol_bundle

    bundle_root_path = run_dir / "run-bundle-root.json"
    if not bundle_root_path.exists():
        return [VerifyCheck(
            key="protocol-semantics",
            status="skip",
            message="No run-bundle-root.json found — cannot run protocol-semantic validation",
            severity="info",
        )]

    report = validate_protocol_bundle(bundle_root_path, run_dir=run_dir)
    report_status = report.get("validate/status", "error")
    protocol = report.get("validate/protocol")
    checks = report.get("validate/checks", [])
    evidence_count = report.get("validate/evidence-count", 0)

    results: list[VerifyCheck] = []

    pid = protocol["id"] if protocol else None
    pv = protocol["version"] if protocol else None

    # Cross-check against expected protocol identity.
    # This runs even when the bundle declares no protocol — mismatch is a failure.
    if expected_protocol is not None:
        exp_id, exp_ver = expected_protocol
        if protocol is None:
            results.append(VerifyCheck(
                key="protocol-identity-match",
                status="fail",
                message=f"Protocol identity mismatch: bundle declares none, "
                        f"expected {exp_id} v{exp_ver}",
                severity="required",
            ))
        elif pid != exp_id or pv != exp_ver:
            results.append(VerifyCheck(
                key="protocol-identity-match",
                status="fail",
                message=f"Protocol identity mismatch: bundle declares {pid} v{pv}, "
                        f"expected {exp_id} v{exp_ver}",
                severity="required",
            ))

    # The dispatcher already emits protocol-identity checks.
    # We only add a summary-level error when the dispatcher errored.
    if report_status == "error":
        results.append(VerifyCheck(
            key="protocol-semantics-error",
            status="fail",
            message=f"Protocol-semantic validation error: {report.get('validate/errors', ['unknown'])}",
            severity="required",
        ))

    # Map individual check results
    for vc in checks:
        status = vc.get("status", "skip")
        raw_key = vc.get("check", "unknown")
        message = vc.get("message", "")

        if status == "fail":
            severity = "required"
        elif status == "warn":
            severity = "warning"
        else:
            severity = "info"

        results.append(VerifyCheck(
            key=raw_key,
            status=status,
            message=message,
            severity=severity,
        ))

    # Summary
    if report_status == "not-verified" and require_semantics:
        summary_status = "fail"
    elif report_status == "not-verified":
        summary_status = "not-verified"
    else:
        summary_status = "pass" if report_status == "pass" else (
            "fail" if report_status == "fail" else report_status
        )

    summary_message = (
        f"Protocol: {pid or 'none'} v{pv or '—'}, "
        f"evidence events: {evidence_count}, "
        f"status={report_status}"
    )
    if require_semantics and report_status == "not-verified":
        summary_message += ", REQUIRED but not available"

    summary_check = VerifyCheck(
        key="protocol-semantics-summary",
        status=summary_status,
        message=summary_message,
        severity="required" if summary_status == "fail" else "info",
    )
    results.append(summary_check)

    return results


# ── Main verification ─────────────────────────────────────────────────────

def verify_run(run_dir: str | Path,
               public_key_path: str | None = None,
               expected_protocol: tuple[str, str] | None = None,
               require_protocol_semantics: bool = False) -> VerifyReport:
    run_dir = Path(run_dir).expanduser().resolve()

    if not run_dir.exists():
        return VerifyReport(
            schema_version=SCHEMA_VERSION,
            run_dir=str(run_dir),
            status="fail",
            checks=[VerifyCheck(key="run-dir-exists", status="fail",
                                message=f"Run directory not found: {run_dir}",
                                severity="required").to_dict()],
            summary={"total": 1, "pass": 0, "fail": 1, "warning": 0, "info": 0})

    results: list[VerifyCheck] = []

    # Check required files
    for f in REQUIRED_FILES:
        results.append(check_exists(run_dir, f, severity="required"))

    # Check optional files
    for f in OPTIONAL_FILES:
        results.append(check_exists(run_dir, f, severity="info"))

    # Check required directories
    for d in REQUIRED_DIRS:
        results.append(check_dir_exists(run_dir, d))

    # Check optional directories
    for d in OPTIONAL_DIRS:
        results.append(check_exists(run_dir, d, severity="info"))

    # Structural checks
    results.append(check_bundle_root_valid(run_dir))
    results.append(check_overview_valid(run_dir))
    results.append(check_preflight_valid(run_dir))
    results.append(check_evidence_dag(run_dir))
    results.append(check_no_extra_dirs(run_dir))

    # Sealing integrity checks (warning severity)
    results.append(check_bundle_root_hash(run_dir))
    results.append(check_overview_hash(run_dir))
    results.append(check_bundle_signature(run_dir, public_key_path))
    results.append(check_results_summary(run_dir))
    results.append(check_mechanism_persistence_artifacts(run_dir))

    # Phase C: claims and attestations content validation
    results.extend(check_claims_content(run_dir))
    results.extend(check_attestations_content(run_dir))

    # Anchor content validation
    results.append(check_anchor_content(run_dir))

    # Protocol-semantic validation (dispatched by declared protocol identity)
    results.extend(check_protocol_semantics(
        run_dir,
        expected_protocol=expected_protocol,
        require_semantics=require_protocol_semantics,
    ))

    # Aggregate
    check_dicts = [r.to_dict() for r in results]
    # A check explicitly returning `fail` must never be softened by an
    # accidentally low severity label. Optional checks that were not run
    # return `skip`, `info`, or `warning`, not `fail`.
    required_fails = sum(1 for r in results if r.status == "fail")
    warnings = sum(1 for r in results if r.status == "warning")
    passes = sum(1 for r in results if r.status == "pass")
    infos = sum(1 for r in results if r.severity == "info")

    if required_fails > 0:
        status = "fail"
    elif warnings > 0:
        status = "pass-with-warnings"
    else:
        status = "pass"

    return VerifyReport(
        schema_version=SCHEMA_VERSION,
        run_dir=str(run_dir),
        status=status,
        checks=check_dicts,
        summary={
            "total": len(results),
            "pass": passes,
            "fail": required_fails,
            "warning": warnings,
            "info": infos,
        })


# ── CLI entry point ────────────────────────────────────────────────────────

def main():
    import argparse
    parser = argparse.ArgumentParser(
        description="Forensic run verification")
    parser.add_argument("run_dir", help="Path to forensic run directory")
    parser.add_argument("--public-key",
                        help="Path to Ed25519 public key for signature verification")
    parser.add_argument("--output", "-o",
                        help="Write verification report to file")
    parser.add_argument("--expected-protocol",
                        help="Expected protocol identity, e.g. 'sew/1'. "
                             "Cross-checked against the bundle's :protocol descriptor.")
    parser.add_argument("--require-protocol-semantics",
                        action="store_true",
                        help="Fail if protocol-semantic verification is not available "
                             "(no validator for declared protocol, or legacy bundle).")
    args = parser.parse_args()

    expected_protocol = None
    if args.expected_protocol:
        parts = args.expected_protocol.split("/", 1)
        if len(parts) != 2 or not parts[0] or not parts[1]:
            parser.error("--expected-protocol must be in format '<id>/<version>', e.g. 'sew/1'")
        expected_protocol = (parts[0], parts[1])

    report = verify_run(args.run_dir,
                        public_key_path=args.public_key,
                        expected_protocol=expected_protocol,
                        require_protocol_semantics=args.require_protocol_semantics)

    output = json.dumps(report.to_dict(), indent=2)
    if args.output:
        Path(args.output).expanduser().write_text(output)
        print(f"Verification report written to {args.output}", file=sys.stderr)
    else:
        print(output)

    s = report.summary
    print(f"\nVerify status: {report.status} "
          f"({s['pass']} pass, {s['fail']} fail, "
          f"{s['warning']} warn, {s['info']} info)",
          file=sys.stderr)
    sys.exit(0 if report.status in ("pass", "pass-with-warnings") else 1)


if __name__ == "__main__":
    main()
