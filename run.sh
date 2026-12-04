#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
mkdir -p out
javac --add-modules jdk.httpserver -sourcepath src -d out src/csen503/Main.java
java --add-modules jdk.httpserver -cp out csen503.Main "$@"
