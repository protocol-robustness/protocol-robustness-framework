#!/usr/bin/env bash
set -euo pipefail

SDKMAN_CANDIDATES_DIR="${SDKMAN_CANDIDATES_DIR:-${HOME}/.sdkman/candidates}"
SDKMAN_JAVA_HOME="${SDKMAN_CANDIDATES_DIR}/java/current"

if [[ ! -x "${SDKMAN_JAVA_HOME}/bin/java" ]]; then
  echo "ERROR: SDKMAN current Java is not available at ${SDKMAN_JAVA_HOME}" >&2
  exit 127
fi

export JAVA_HOME="${SDKMAN_JAVA_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"
exec "$@"
