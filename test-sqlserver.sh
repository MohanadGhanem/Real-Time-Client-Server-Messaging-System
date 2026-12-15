#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
if [ "${CSEN503_SQL_TEST_CONFIRM:-}" != "development" ]; then
  echo 'ERROR: Set CSEN503_SQL_TEST_CONFIRM=development only for a disposable development DB.' >&2
  exit 1
fi
mvn -q compile exec:java -Dexec.mainClass=csen503.SqlServerIntegrationSelfTest
