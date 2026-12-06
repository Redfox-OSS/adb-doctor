#!/bin/bash
# Scenario tests for adb-doctor.sh. Uses tests/fake-adb, so no real adb server or phone is touched.
#   tests/run.sh            run everything
set -u
cd "$(dirname "$0")/.." || exit 1
DOCTOR=./adb-doctor.sh
PASS=0; FAIL=0
LOG=$(mktemp)
export ADB_PATH="$PWD/tests/fake-adb" FAKE_LOG="$LOG" ADB_DOCTOR_TEST_WAIT=0 ADB_DOCTOR_TEST_BONJOUR="" ADB_DOCTOR_TEST_RESOLVE=""
TAB=$(printf '\t')
PHONE="adb-FAKE123-abc${TAB}_adb-tls-connect._tcp${TAB}192.0.2.9:40343"
PAIRING="adb-FAKE123-abc${TAB}_adb-tls-pairing._tcp${TAB}192.0.2.9:37000"

run() { : > "$LOG"; OUT=$("$@" 2>&1); RC=$?; }
expect() {   # expect DESCRIPTION PATTERN  (grep -E against the last output)
  if printf '%s\n' "$OUT" | grep -qE "$2"; then PASS=$((PASS+1)); else FAIL=$((FAIL+1)); printf 'FAIL: %s\n  wanted /%s/\n%s\n\n' "$1" "$2" "$OUT"; fi
}
refute() {
  if printf '%s\n' "$OUT" | grep -qE "$2"; then FAIL=$((FAIL+1)); printf 'FAIL: %s\n  did not want /%s/\n%s\n\n' "$1" "$2" "$OUT"; else PASS=$((PASS+1)); fi
}
expect_rc() { if [ "$RC" = "$2" ]; then PASS=$((PASS+1)); else FAIL=$((FAIL+1)); printf 'FAIL: %s: exit %s, wanted %s\n%s\n\n' "$1" "$RC" "$2" "$OUT"; fi; }
calls() { OUT=$(cat "$LOG"); }

# 1. Healthy: connected over Wi-Fi, nothing else to do.
FAKE_DEVICES="adb-FAKE123-abc._adb-tls-connect._tcp device product:x model:SM_S911B device:x transport_id:3" \
FAKE_SERVICES="$PHONE" run $DOCTOR diagnose --machine
expect "healthy result" "^@@result${TAB}connected${TAB}Connected over Wi-Fi: SM S911B"
expect_rc "healthy exit" 0
refute "healthy skips network" "^@@step${TAB}network"

# 2. Lost pairing: advertised, connect refused, port open.
FAKE_SERVICES="$PHONE" FAKE_CONNECT=refused ADB_DOCTOR_TEST_PROBE=open run $DOCTOR diagnose --fix --machine
expect "lost pairing is named" "pairing is lost"
expect "asks for pairing" "^@@action${TAB}pair${TAB}"
expect "not connected" "^@@result${TAB}not_connected${TAB}Pair this Mac"
expect_rc "lost pairing exit" 1

# 3. Pairing service visible: the pair action carries its address.
FAKE_SERVICES="$PHONE
$PAIRING" FAKE_CONNECT=refused ADB_DOCTOR_TEST_PROBE=open run $DOCTOR diagnose --fix --machine
expect "pair action pre-filled" "^@@action${TAB}pair${TAB}192.0.2.9:37000$"

# 4. Port changed (connection refused at TCP level).
FAKE_SERVICES="$PHONE" FAKE_CONNECT=refused ADB_DOCTOR_TEST_PROBE=refused run $DOCTOR diagnose --fix --machine
expect "port changed" "port changed"
expect "suggests restart" "^@@action${TAB}restart"

# 5. Stale discovery: adb sees nothing, Bonjour sees the phone; --fix restarts adb and connects to the resolved address.
ADB_DOCTOR_TEST_BONJOUR="adb-FAKE123-abc" ADB_DOCTOR_TEST_RESOLVE="192.0.2.9:40343" FAKE_CONNECT=ok run $DOCTOR diagnose --fix --machine
expect "stale discovery named" "discovery is stale"
calls; expect "restarted adb" "^kill-server"; expect "connected to resolved address" "^connect 192.0.2.9:40343"

# 6. Nothing advertised at all.
run $DOCTOR diagnose --machine
expect "nothing advertised" "Nothing on this network advertises"
expect "manual connect offered" "^@@action${TAB}manual_connect"
expect "wireless debugging hint" "^@@action${TAB}enable_wireless_debugging"
expect "network step runs" "^@@step${TAB}network"
expect "local network action" "^@@action${TAB}local_network"

# 7. Read-only diagnose changes nothing.
FAKE_SERVICES="$PHONE" ADB_DOCTOR_TEST_BONJOUR="adb-FAKE123-abc" run $DOCTOR diagnose --machine
calls; refute "read-only: no restart" "^kill-server"; refute "read-only: no connect" "^connect"

# 8. Unauthorized device.
FAKE_DEVICES="192.0.2.9:5555 unauthorized transport_id:9" run $DOCTOR diagnose --machine
expect "unauthorized" "^@@log${TAB}fail${TAB}Unauthorized over Wi-Fi"

# 9. adb missing.
run env -i HOME=/nonexistent PATH=/usr/bin:/bin ADB_PATH= /bin/bash $DOCTOR diagnose --machine
expect "no adb" "^@@result${TAB}no_adb"
expect_rc "no adb exit" 2

# 10. adb server hung.
FAKE_HANG=1 ADB_TIMEOUT=1 run $DOCTOR diagnose --machine
expect "server hung" "^@@log${TAB}fail${TAB}adb server did not answer"
expect "restart offered" "^@@action${TAB}restart"

# 11. Pairing through stdin.
FAKE_SERVICES="$PHONE" run sh -c "echo 123456 | FAKE_CONNECT=ok $DOCTOR pair 192.0.2.9:37000 --machine"
expect "paired" "^@@log${TAB}fixed${TAB}Paired with 192.0.2.9:37000"
calls; refute "code never on the command line" "123456"
FAKE_PAIR=wrong run sh -c "echo 654321 | $DOCTOR pair 192.0.2.9:37000 --machine"
expect "wrong code" "wrong or expired code"
run sh -c "echo 12 | $DOCTOR pair 192.0.2.9:37000 --machine"
expect "short code rejected" "must be 6 digits"

# 12. Device list.
FAKE_DEVICES="adb-FAKE123-abc._adb-tls-connect._tcp device model:SM_S911B
R5CX123 device usb:1-1 model:Pixel_8" FAKE_SERVICES="$PHONE
adb-OTHER-xyz${TAB}_adb-tls-connect._tcp${TAB}192.0.2.20:41000
$PAIRING" run $DOCTOR devices
expect "wifi device row" "^@@device${TAB}adb-FAKE123-abc._adb-tls-connect._tcp${TAB}device${TAB}wifi${TAB}SM S911B$"
expect "usb device row" "^@@device${TAB}R5CX123${TAB}device${TAB}usb${TAB}Pixel 8$"
expect "connected service flagged" "^@@service${TAB}connect${TAB}adb-FAKE123-abc${TAB}192.0.2.9:40343${TAB}1$"
expect "new service connectable" "^@@service${TAB}connect${TAB}adb-OTHER-xyz${TAB}192.0.2.20:41000${TAB}0$"
expect "pairing service" "^@@service${TAB}pairing${TAB}"

# 13. End to end: lost pairing, pair, then the phone connects on its own.
STATE=$(mktemp -d)
export FAKE_STATE="$STATE"
FAKE_SERVICES="$PHONE" ADB_DOCTOR_TEST_PROBE=open run $DOCTOR diagnose --fix --machine
expect "e2e: needs pairing" "^@@action${TAB}pair"
FAKE_SERVICES="$PHONE" run sh -c "echo 246810 | $DOCTOR pair 192.0.2.9:37000 --machine"
expect "e2e: connects after pairing" "^@@log${TAB}fixed${TAB}Connected to 192.0.2.9:40343"
FAKE_SERVICES="$PHONE" run $DOCTOR diagnose --fix --machine
expect "e2e: healthy afterwards" "^@@result${TAB}connected"
unset FAKE_STATE; rm -rf "$STATE"

rm -f "$LOG"
printf '%d passed, %d failed\n' "$PASS" "$FAIL"
[ "$FAIL" = 0 ]
