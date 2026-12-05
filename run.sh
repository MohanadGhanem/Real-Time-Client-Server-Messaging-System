#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
if ! command -v mvn >/dev/null 2>&1; then
  echo "ERROR: Apache Maven required. See README.md" >&2
  exit 1
fi
if [ "$#" -gt 0 ]; then
  mvn -q compile exec:java -Dexec.mainClass=csen503.Main "-Dexec.args=$1"
else
  mvn -q compile exec:java -Dexec.mainClass=csen503.Main
fi
