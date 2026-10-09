#!/bin/sh
set -eu
repo_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$repo_dir"
python3 scripts/build-vector-assets.py
python3 scripts/sync-android-assets.py
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
