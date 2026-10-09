#!/bin/sh
# Explicit diagnostic sweep: all amplifier byte values 255..40, no feedback waits.
set -eu
ADB=${ADB:-"$HOME/Library/Android/sdk/platform-tools/adb"}
SERIAL=${1:-192.168.1.134:5555}
"$ADB" -s "$SERIAL" shell cmd deviceidle tempwhitelist -d 15000 dev.crown.headunit
"$ADB" -s "$SERIAL" shell am startservice \
  -n dev.crown.headunit/.FytProbeService \
  --ez ampSweep true --es testId amplifier-full-sweep
