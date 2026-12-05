#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
mvn -q -DskipTests compile
mvn -q exec:java -Dexec.mainClass=csen503.ConnectionManagerSelfTest
