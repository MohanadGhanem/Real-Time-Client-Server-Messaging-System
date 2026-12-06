#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
mkdir -p out
javac -encoding UTF-8 -sourcepath src -d out src/csen503/UserRoutingSelfTest.java
java -cp out csen503.UserRoutingSelfTest
