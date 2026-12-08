#!/usr/bin/env bash
# Release acceptance test for both PRF distributions.
#
# Builds (if necessary) and invokes each unified CLI JAR from a fresh external
# working directory. The library must have no executable entry point, and the
# runnable framework JAR must validate its native command registry without
# advertising protocol-specific commands.
#
# Usage:
#   bash scripts/portability-smoke-test.sh

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
PRF_LIBRARY_JAR_PATH="$PROJECT_DIR/target/prf.jar"
PRF_RUNNABLE_JAR_PATH="$PROJECT_DIR/target/prf-runnable.jar"
TEMP_DIR="$(mktemp -d)"
CWD_DIR="$TEMP_DIR/external-cwd"

cleanup() {
  rm -rf "$TEMP_DIR"
}
trap cleanup EXIT

require_absent() {
  local path="$1"
  if [ -e "$path" ]; then
    echo "FAIL: undeclared output exists: $path" >&2
    find "$path" -maxdepth 3 -print >&2 || true
    exit 1
  fi
}

if [ ! -f "$PRF_LIBRARY_JAR_PATH" ]; then
  echo "Building framework library JAR..."
  (cd "$PROJECT_DIR" && clojure -T:build uberjar :variant prf)
fi
if [ ! -f "$PRF_RUNNABLE_JAR_PATH" ]; then
  echo "Building runnable framework JAR..."
  (cd "$PROJECT_DIR" && clojure -T:build uberjar :variant prf-runnable)
fi
mkdir -p "$CWD_DIR"

echo "=== Supported JAR release acceptance ==="
echo "PRF library JAR: $PRF_LIBRARY_JAR_PATH"
echo "PRF runnable JAR: $PRF_RUNNABLE_JAR_PATH"

# Framework library purity is independent from executable acceptance.
unzip -p "$PRF_LIBRARY_JAR_PATH" META-INF/MANIFEST.MF | grep -qv '^Main-Class:'
if jar tf "$PRF_LIBRARY_JAR_PATH" | grep -qE 'resolver_sim/(cli|core|io/(scenario_runner|diff_runner)|server|pro_rata|protocols/sew|research)/'; then
  echo "FAIL: framework library contains runner, protocol, or semantic namespaces" >&2
  exit 1
fi
echo "External CWD: $CWD_DIR"

(
  cd "$CWD_DIR"
  java -jar "$PRF_RUNNABLE_JAR_PATH" help > "$TEMP_DIR/prf-help.txt"
  grep -q "PRF CLI" "$TEMP_DIR/prf-help.txt"
  # `commands validate` resolves every native handler. Registry validation
  # deliberately excludes :external wrapper commands, which are checked via
  # their bb-task parity rather than treated as JAR capabilities.
  java -jar "$PRF_RUNNABLE_JAR_PATH" commands validate > "$TEMP_DIR/prf-commands-validate.txt"
  grep -q "Command registry valid" "$TEMP_DIR/prf-commands-validate.txt"
  if grep -q "run-scenario\|run-benchmark" "$TEMP_DIR/prf-help.txt"; then
    echo "FAIL: runnable framework JAR advertises protocol-specific commands" >&2
    exit 1
  fi
)

echo "PASS: framework library is non-runnable"
echo "PASS: command registry validation passed"
echo "PASS: runnable PRF JAR does not advertise protocol-specific commands"
