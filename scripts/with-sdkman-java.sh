#!/usr/bin/env bash
set -euo pipefail

if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
  RESOLVED_JAVA_HOME="${JAVA_HOME}"
else
  SDKMAN_CANDIDATES_DIR="${SDKMAN_CANDIDATES_DIR:-${HOME}/.sdkman/candidates}"
  SDKMAN_JAVA_HOME="${SDKMAN_CANDIDATES_DIR}/java/current"
  if [[ ! -x "${SDKMAN_JAVA_HOME}/bin/java" ]]; then
    echo "ERROR: Java is unavailable (JAVA_HOME and SDKMAN current Java are unset or invalid)" >&2
    exit 127
  fi
  RESOLVED_JAVA_HOME="${SDKMAN_JAVA_HOME}"
fi

export JAVA_HOME="${RESOLVED_JAVA_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"
exec "$@"
