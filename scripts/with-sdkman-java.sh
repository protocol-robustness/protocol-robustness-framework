#!/usr/bin/env bash
set -euo pipefail

SDKMAN_CANDIDATES_DIR="${SDKMAN_CANDIDATES_DIR:-${HOME}/.sdkman/candidates}"
SDKMAN_JAVA_HOME="${SDKMAN_CANDIDATES_DIR}/java/current"

if [[ -x "${SDKMAN_JAVA_HOME}/bin/java" ]]; then
  SELECTED_JAVA_HOME="${SDKMAN_JAVA_HOME}"
elif [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
  SELECTED_JAVA_HOME="${JAVA_HOME}"
else
  echo "ERROR: Java is unavailable: checked ${SDKMAN_JAVA_HOME} and JAVA_HOME" >&2
  exit 127
fi

export JAVA_HOME="${SELECTED_JAVA_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"
exec "$@"
