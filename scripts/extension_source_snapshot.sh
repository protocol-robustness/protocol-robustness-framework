#!/usr/bin/env bash
# Create a reproducible source snapshot of the sibling prf-extensions repository.
#
# Prints the snapshot directory. The caller owns cleanup. The default is the
# committed HEAD of the sibling checkout, so uncommitted work in another agent's
# workspace cannot change qualification results.
#
# Overrides:
#   PRF_EXTENSIONS_ROOT  path to the sibling checkout
#   PRF_EXTENSIONS_REF   git revision to archive (default: HEAD)
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
extension_root="${PRF_EXTENSIONS_ROOT:-$repo_root/../../prf-extensions}"
extension_ref="${PRF_EXTENSIONS_REF:-HEAD}"

if [[ ! -d "$extension_root" ]]; then
  printf 'prf-extensions checkout not found: %s\n' "$extension_root" >&2
  exit 1
fi

snapshot_dir="$(mktemp -d "${TMPDIR:-/tmp}/prf-extensions-snapshot.XXXXXX")"
if ! git -C "$extension_root" archive "$extension_ref" | tar -x -C "$snapshot_dir"; then
  rm -rf "$snapshot_dir"
  printf 'failed to archive prf-extensions ref %s from %s\n' \
    "$extension_ref" "$extension_root" >&2
  exit 1
fi

printf '%s\n' "$snapshot_dir"
