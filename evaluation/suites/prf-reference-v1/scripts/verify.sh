#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REPO_ROOT="$(cd "$ROOT/../../.." && pwd)"
ACTUAL="$ROOT/actual"
EXPECTED="$ROOT/expected"

SUITE="${ROOT##*/}"

# ── Stale hash sidecar guard ─────────────────────────────────────────────
stale="$(find "$EXPECTED" -name '*.json.sha256' -maxdepth 3 2>/dev/null | head -5)"
if [[ -n "$stale" ]]; then
  echo "FAIL $SUITE: stale *.json.sha256 orphan files detected (use basename.sha256 instead):"
  echo "$stale"
  exit 1
fi

canon() {
  python3 - <<'PY' "$1"
import json,sys
p=sys.argv[1]
obj=json.load(open(p))
print(json.dumps(obj, separators=(",",":"), sort_keys=True))
PY
}

report_json_diff() {
  local expected_file="$1"
  local actual_file="$2"
  python3 "$REPO_ROOT/scripts/json_diff_report.py" "$expected_file" "$actual_file" || true
}

# ── Pass count check ────────────────────────────────────────────────────

SUMMARY="$ACTUAL/summary.json"
echo "DEBUG: Checking for $SUMMARY"
ls -l "$SUMMARY"
[[ -f "$SUMMARY" ]] || { echo "FAIL missing summary.json (ACTUAL: $ACTUAL)"; exit 1; }

PASSED=$(python3 -c "import json; print(json.load(open('$SUMMARY'))['passed'])")
FAILED=$(python3 -c "import json; print(json.load(open('$SUMMARY'))['failed'])")
TOTAL=$(python3 -c "import json; print(json.load(open('$SUMMARY'))['scenario_count'])")

if [[ "$FAILED" -ne 0 ]]; then
  echo "FAIL $SUITE: $FAILED/$TOTAL scenarios failed"
  exit 1
fi
if [[ "$PASSED" -ne "$TOTAL" ]]; then
  echo "FAIL $SUITE: passed $PASSED != total $TOTAL"
  exit 1
fi
if [[ "$PASSED" -lt "$TOTAL" ]]; then
  echo "FAIL $SUITE: passed $PASSED < total $TOTAL"
  exit 1
fi
echo "PASS count: $PASSED/$TOTAL scenarios passed"

# ── Per-scenario pass-count assertions ──────────────────────────────────

SCENARIO_RESULTS="$ACTUAL/scenario-results.json"
python3 - "$SCENARIO_RESULTS" "$SUMMARY" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
summary = json.load(open(sys.argv[2]))
expected_ids = [
    "yield-shared-liquidity-v1",
    "yield-auto-shortfall-v1",
    "yield-adversarial-shortfall-v1",
    "yield-largest-remainder-pro-rata-v1",
]
results = data.get("results")
if not isinstance(results, list) or len(results) != len(expected_ids):
    print(f"FAIL scenario coverage: expected {len(expected_ids)} results")
    sys.exit(1)
actual_ids = [r.get("scenario_id") for r in results]
if actual_ids != expected_ids or len(set(actual_ids)) != len(expected_ids):
    print(f"FAIL scenario identity/order: expected {expected_ids}, got {actual_ids}")
    sys.exit(1)
if (summary.get("scenario_count") != len(expected_ids)
        or summary.get("passed") != len(expected_ids)
        or summary.get("failed") != 0):
    print("FAIL summary does not account for all four passing scenarios")
    sys.exit(1)
errors = []
for r in results:
    sid = r.get("scenario_id", "?")
    ef = r.get("expectations_failed")
    ep = r.get("expectations_passed")
    en = r.get("expectations_not_evaluated")
    et = r.get("expectations_total")
    ip = r.get("invariants_passed")
    invf = r.get("invariants_failed")
    status = r.get("status", "?")
    if not all(isinstance(v, int) for v in (ef, ep, en, et, ip, invf)):
        errors.append(f"{sid}: missing or invalid expectation/invariant counts")
    elif ef != 0 or ep != et or en != 0 or et <= 0:
        errors.append(f"{sid}: expectations incomplete or failed ({ep}/{et}, failed={ef}, not_evaluated={en})")
    if isinstance(ip, int) and ip <= 0:
        errors.append(f"{sid}: no invariants were evaluated")
    if isinstance(invf, int) and invf != 0:
        errors.append(f"{sid}: {invf} invariant(s) failed")
    if status != "pass":
        errors.append(f"{sid}: status is '{status}' not 'pass'")
if errors:
    print("FAIL per-scenario checks:")
    for e in errors:
        print(" -", e)
    sys.exit(1)
else:
    print(f"PASS per-scenario: {len(results)} scenario(s) covered; expectations and invariants passed")
PY

# ── JSON content and hash verification ──────────────────────────────────

FILES=(summary scenario-results invariants economic-results evidence-matrix)
for base in "${FILES[@]}"; do
  [[ -f "$ACTUAL/$base.json" ]] || { echo "FAIL missing actual file: $base.json"; exit 1; }
  [[ -f "$EXPECTED/$base.json" ]] || { echo "FAIL missing expected file: $base.json"; exit 1; }
  [[ -f "$EXPECTED/$base.sha256" ]] || { echo "FAIL missing expected hash: $base.sha256"; exit 1; }

  a="$(canon "$ACTUAL/$base.json")"
  e="$(canon "$EXPECTED/$base.json")"
  if [[ "$a" != "$e" ]]; then
    echo "FAIL canonical content mismatch: $base.json"
    report_json_diff "$EXPECTED/$base.json" "$ACTUAL/$base.json"
    exit 1
  fi

  ACTUAL_HASH=$(sha256sum "$ACTUAL/$base.json" | awk '{print $1}')
  EXPECTED_HASH=$(tr -d '[:space:]' < "$EXPECTED/$base.sha256")
  [[ "$ACTUAL_HASH" == "$EXPECTED_HASH" ]] || { echo "FAIL hash mismatch: $base.json"; exit 1; }
done

# ── Trace verification ───────────────────────────────────────────────────

shopt -s nullglob
traces=("$EXPECTED/traces/"*.trace.json)
if [[ ${#traces[@]} -gt 0 ]]; then
  for trace_path in "${traces[@]}"; do
    trace_name="$(basename "$trace_path")"
    actual_trace="$ACTUAL/traces/$trace_name"
    expected_hash="${trace_path%.json}.sha256"
    [[ -f "$actual_trace" ]] || { echo "FAIL missing actual trace: $trace_name"; exit 1; }
    [[ -f "$expected_hash" ]] || { echo "FAIL missing expected hash: $trace_name"; exit 1; }
    A_TRACE=$(sha256sum "$actual_trace" | awk '{print $1}')
    E_TRACE=$(tr -d '[:space:]' < "$expected_hash")
    if [[ "$A_TRACE" != "$E_TRACE" ]]; then
      echo "FAIL trace hash mismatch: $trace_name"
      report_json_diff "$trace_path" "$actual_trace"
      exit 1
    fi
  done
fi

echo "PASS verify-$SUITE"
echo "PASS all pinned artifact and trace checks."
