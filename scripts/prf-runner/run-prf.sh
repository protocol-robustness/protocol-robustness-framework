#!/usr/bin/env bash
# Run the candidate PRF JAR after checking its reviewed artifact pin.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
JAR="${PRF_JAR:-$REPO_ROOT/target/prf-runner-sew-0.1.0-uber.jar}"
LOCK="$REPO_ROOT/scripts/prf-runner/artifact-lock.json"

expected_root="$(python3 -c "import json;print(json.load(open('$LOCK'))['artifact_content_root'])")"
actual_root="$(python3 "$REPO_ROOT/scripts/conformance/artifact-content-root.py" "$JAR")"
if [[ "$expected_root" != "$actual_root" ]]; then
  echo "PRF JAR content root mismatch: expected $expected_root, got $actual_root" >&2
  exit 3
fi

exec java -cp "$JAR" clojure.main -m resolver-sim.cli.main "$@"
