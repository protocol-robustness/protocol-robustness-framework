#!/usr/bin/env bash
# Compute the conformance vector-set root from the pinned Sew distribution.
#
# The vector-set root identifies the exact corpus the native Rust kernel was
# tested against. It is a SHA-256 over the vector suite ordered by vector_id,
# committing each vector's vector_id and its full expected public-value
# projection. Source and artifact identities are recorded separately by the
# distribution provenance and strict workspace snapshot.
#
# Prints: <hex-root> <vector-count>
set -euo pipefail

DEMO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PRF_JAR="${PRF_JAR:-$DEMO_ROOT/target/prf-runner-sew-0.1.0-uber.jar}"

java -jar "$PRF_JAR" -m resolver-sim.cli.main allocation vectors | python3 -c '
import json, sys, hashlib

vectors = json.load(sys.stdin)
ordered = sorted(vectors, key=lambda v: v["vector_id"])

h = hashlib.sha256()
for v in ordered:
    h.update(v["vector_id"].encode("utf-8"))
    h.update(b"\x00")
    h.update(json.dumps(v["expected"], sort_keys=True, separators=(",", ":")).encode("utf-8"))
    h.update(b"\x00")

print(h.hexdigest(), len(ordered))
'
