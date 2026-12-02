#!/usr/bin/env bash
set -euo pipefail
keeper_client_script="$1"
keeper_pointer_source="$2"
keeper_pointer_evidence="$3"
: "${JAVA_HOME:?Exact hosted Java runtime is required}"
"$JAVA_HOME/bin/java" -Xmx128m -Djava.awt.headless=false "$keeper_pointer_source" "$keeper_pointer_evidence" > "$keeper_pointer_evidence/native-pointer-console.log" 2>&1 &
keeper_pointer_pid=$!
keeper_pointer_cleanup() {
  kill "$keeper_pointer_pid" 2>/dev/null || true
  wait "$keeper_pointer_pid" 2>/dev/null || true
}
trap keeper_pointer_cleanup EXIT
bash "$keeper_client_script"
