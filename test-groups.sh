#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
mkdir -p out
javac -sourcepath src -d out src/csen503/GroupSyncSelfTest.java
java -cp out csen503.GroupSyncSelfTest
