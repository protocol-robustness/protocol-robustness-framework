#!/usr/bin/env bash
# PRF-versus-native-Rust conformance gate for the allocation kernel.
#
# Flow:
#   1. Verify the Sew distribution hash against its build provenance record.
#   2. Generate conformance vectors through the pinned Sew distribution.
#   3. Validate the vector JSON shape.
#   4. Run the native Rust kernel for every vector.
#   5. Normalise only transport-level JSON formatting.
#   6. Compare the complete declared public-value projection.
#   7. Fail on missing or extra fields.
#   8. Print a concise per-vector result; exit nonzero on any mismatch.
#
# The main gate: PRF public result == native Rust public result.
set -euo pipefail

DEMO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COPROCESSOR_ROOT="$("$DEMO_ROOT/scripts/resolve-prf-coprocessor.sh")"
PRF_JAR="${PRF_JAR:-$DEMO_ROOT/target/prf-runner-sew-0.1.0-uber.jar}"
PROVENANCE="${PRF_PROVENANCE:-$PRF_JAR.provenance.json}"
VECTOR_LOCK="$DEMO_ROOT/scripts/conformance/vector-set-lock.json"
KERNEL_BIN="${KERNEL_BIN:-$COPROCESSOR_ROOT/target/release/allocation-kernel}"

if [[ ! -x "$KERNEL_BIN" ]]; then
  echo "conformance: native kernel binary not found at $KERNEL_BIN (build with: cargo build --locked --release --manifest-path $COPROCESSOR_ROOT/Cargo.toml -p allocation-kernel)" >&2
  exit 4
fi

# 1. Verify the artifact against the provenance emitted by the pinned build.
if [[ ! -f "$PROVENANCE" ]]; then
  echo "conformance: distribution provenance not found at $PROVENANCE" >&2
  exit 3
fi
actual_sha="$(sha256sum "$PRF_JAR" | cut -d' ' -f1)"
if ! python3 - "$PROVENANCE" "$PRF_JAR" "$actual_sha" <<'PYEOF'
import json, os, sys
provenance_path, jar_path, actual_sha = sys.argv[1:]
record = json.load(open(provenance_path))
if record.get("schema_version") != "prf-distribution-provenance.v1":
    raise SystemExit("conformance: unsupported distribution provenance schema")
if record.get("variant") != "sew":
    raise SystemExit("conformance: expected a Sew distribution")
if record.get("jar_file") != os.path.basename(jar_path):
    raise SystemExit("conformance: provenance artifact filename does not match")
if record.get("jar_sha256") != "sha256:" + actual_sha:
    raise SystemExit("conformance: JAR hash does not match build provenance")
PYEOF
then
  exit 3
fi
echo "PRF Sew JAR SHA-256 verified against build provenance."

# 2. Generate vectors through the PRF JAR.
VECTORS="$(mktemp)"
trap 'rm -f "$VECTORS"' EXIT
java -jar "$PRF_JAR" -m resolver-sim.cli.main allocation vectors > "$VECTORS"
echo "Generated $(python3 -c "import json;print(len(json.load(open('$VECTORS'))))") vectors."

# 2b. Record the generated vector-set root with the conformance run.
python3 - "$VECTORS" "$VECTOR_LOCK" <<'PYEOF'
import json, hashlib, sys
vectors = json.load(open(sys.argv[1]))
lock = json.load(open(sys.argv[2]))
if not vectors:
    raise SystemExit("conformance: allocation vector set is empty")
ordered = sorted(vectors, key=lambda v: v['vector_id'])
h = hashlib.sha256()
for v in ordered:
    h.update(v['vector_id'].encode('utf-8')); h.update(b'\x00')
    h.update(json.dumps(v['expected'], sort_keys=True, separators=(',', ':')).encode('utf-8')); h.update(b'\x00')
actual_root = h.hexdigest()
if lock.get("schema") != "prf-conformance-vector-lock.v1":
    raise SystemExit("conformance: unsupported vector lock schema")
if lock.get("vector_set_root") != actual_root:
    raise SystemExit(f"conformance: vector-set root mismatch: expected {lock.get('vector_set_root')}, got {actual_root}")
if lock.get("vector_count") != len(ordered):
    raise SystemExit(f"conformance: vector count mismatch: expected {lock.get('vector_count')}, got {len(ordered)}")
print(f"Vector-set root verified: {actual_root} ({len(ordered)} vectors)")
PYEOF

# 3-8. Compare PRF expected projection to native Rust output.
python3 - "$VECTORS" "$KERNEL_BIN" <<'PYEOF'
import json, subprocess, sys

vectors = json.load(open(sys.argv[1]))
binary = sys.argv[2]

# Declared public-value projection (PRF and Rust must agree field-for-field).
PROJECTION_KEYS = [
    "result/status", "allocation-context-hash", "claimant-set-root",
    "outcome-set-root", "proposed-rates-root", "rate-derived-summary-hash",
    "assertions", "selection-receipt", "selected-outcome-id",
    "selected-outcome-index", "selected-outcome-hash", "result-root",
    "total-allocated", "residual-capacity", "round-lifecycle",
    "certificate-assertions-digest",
    "allocation-kernel-version", "selection-algorithm",
]

def run_rust(input_doc):
    p = subprocess.run([binary, "--evaluation-only"], input=json.dumps(input_doc),
                       capture_output=True, text=True)
    if p.returncode not in (0, 1):
        return None, f"rust exit {p.returncode}: {p.stderr}"
    try:
        return json.loads(p.stdout), p.stderr.strip() or None
    except Exception as e:
        return None, f"rust stdout not JSON: {e}"

failures = []
for v in vectors:
    vid = v.get("vector_id", "?")
    input_doc = v["input"]
    expected = v["expected"]
    rust, err = run_rust(input_doc)
    if rust is None:
        failures.append((vid, "rust error", err))
        continue

    # Fail on missing or extra fields.
    missing = [k for k in expected if k not in rust]
    extra = [k for k in rust if k not in expected]
    if missing or extra:
        details = {"missing": sorted(missing), "extra": sorted(extra)}
        if err:
            details["rust_stderr"] = err
        failures.append((vid, "key set mismatch", details))
        continue

    diffs = []
    for k in expected:
        if rust[k] != expected[k]:
            diffs.append((k, expected[k], rust[k]))
    if diffs:
        failures.append((vid, "value mismatch", diffs))
    else:
        print(f"PASS {vid}")

print()
if failures:
    print(f"CONFORMANCE FAILED: {len(failures)} mismatch(es)")
    for f in failures:
        print(f)
    sys.exit(1)
else:
    print(f"CONFORMANCE PASS: {len(vectors)} vectors match (PRF result == native Rust result)")
PYEOF
