#!/bin/sh
set -eu
cd "$(dirname "$0")"
node tests/group-scalability-core.test.js
node tests/group-scalability-page.test.js
