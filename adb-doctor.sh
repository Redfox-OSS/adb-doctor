#!/bin/bash
# adb-doctor: troubleshoot Android wireless debugging (adb over Wi-Fi) on macOS.
#
#   adb-doctor.sh                   interactive menu
#   adb-doctor.sh diagnose          walk every check, report, change nothing
#   adb-doctor.sh diagnose --fix    same, and apply safe fixes (restart adb server, reconnect, connect)
#   adb-doctor.sh devices           connected devices and devices advertising on Wi-Fi
#   adb-doctor.sh restart           restart the adb server
#   adb-doctor.sh connect [IP:PORT] connect to the advertised device, or the given address
#   adb-doctor.sh pair [IP:PORT]    pair; the 6-digit code is read from the terminal or stdin, never stored
#   adb-doctor.sh usb-to-wifi       switch a USB-connected phone to adb over Wi-Fi (adb tcpip 5555)
#   adb-doctor.sh disconnect SERIAL disconnect one Wi-Fi device
#
# Options: --machine (tab-separated @@ lines for the Android Studio plugin, see docs/PROTOCOL.md),
#          --no-color, --yes (accept every fix in the menu), --version, -h/--help
# Exit codes for diagnose: 0 a Wi-Fi device is connected, 1 problem found, 2 adb missing.

set -u

VERSION="2.0.0"
MIN_ADB_MAJOR=30   # adb pair / mdns need platform-tools 30+
TCP_PORT=5555

# ---------- options that shape output ----------
MACHINE=0
USE_COLOR=1
[ -t 1 ] || USE_COLOR=0
[ -n "${NO_COLOR:-}" ] && USE_COLOR=0
for a in "$@"; do
  case "$a" in
    --no-color) USE_COLOR=0 ;;
    --machine) MACHINE=1; USE_COLOR=0 ;;
  esac
done

if [ "$USE_COLOR" = 1 ]; then
  C_OK=$'\033[32m'; C_BAD=$'\033[31m'; C_WARN=$'\033[33m'; C_INFO=$'\033[36m'; C_B=$'\033[1m'; C_0=$'\033[0m'
else
  C_OK=""; C_BAD=""; C_WARN=""; C_INFO=""; C_B=""; C_0=""
fi

# ---------- output ----------
one_line() { printf '%s' "$*" | tr '\t\n' '  '; }
emit() {   # emit LEVEL TEXT
  if [ "$MACHINE" = 1 ]; then printf '@@log\t%s\t%s\n' "$1" "$(one_line "$2")"; return; fi
  case "$1" in
    ok)     printf '%s[ OK ]%s %s\n' "$C_OK" "$C_0" "$2" ;;
    fail)   printf '%s[FAIL]%s %s\n' "$C_BAD" "$C_0" "$2" ;;
    warn)   printf '%s[WARN]%s %s\n' "$C_WARN" "$C_0" "$2" ;;
    info)   printf '%s[ .. ]%s %s\n' "$C_INFO" "$C_0" "$2" ;;
    fixed)  printf '%s[FIXD]%s %s\n' "$C_OK" "$C_0" "$2" ;;
    next)   printf '%s  -> %s%s\n' "$C_B" "$2" "$C_0" ;;
    detail) printf '       %s\n' "$2" ;;
  esac
}
ok()    { emit ok "$*"; }
bad()   { emit fail "$*"; }
warn()  { emit warn "$*"; }
info()  { emit info "$*"; }
fixed() { emit fixed "$*"; }
next()  { emit next "$*"; }
indent(){ local l; while IFS= read -r l; do [ -n "$l" ] && emit detail "$l"; done; }

STEP_NO=0
step() {   # step ID TITLE
  STEP_NO=$((STEP_NO + 1))
  if [ "$MACHINE" = 1 ]; then printf '@@step\t%s\t%s\n' "$1" "$2"
  else printf '\n%s== %s. %s ==%s\n' "$C_B" "$STEP_NO" "$2" "$C_0"; fi
}
# A fix only the user (or the plugin's UI) can carry out. Humans get the hint from next().
action() { [ "$MACHINE" = 1 ] && printf '@@action\t%s\t%s\n' "$1" "${2:-}"; return 0; }

# Run a command with a timeout (macOS has no `timeout`): with_timeout SECS cmd...
with_timeout() {
  local secs=$1; shift
  perl -e 'alarm shift; exec @ARGV or die "exec failed: $!\n"' "$secs" "$@"
}

# ---------- state ----------
ADB=""
INTERACTIVE=0
APPLY_FIXES=0
ASSUME_YES=0
SERVER_RESTARTED=0
CONNECT_SERVICES=""   # lines: name<TAB>ip:port
PAIRING_SERVICES=""
WIFI_DEVICES=""       # `adb devices -l` lines for network serials
USB_DEVICES=""
NEEDS_PAIRING=0
PAIR_HINT=""          # IP of a phone that needs pairing
CONNECT_FAILED=0

confirm() {
  # confirm "question" -> 0 yes / 1 no. Non-interactive: yes only with --fix.
  if [ "$INTERACTIVE" = 0 ]; then
    [ "$APPLY_FIXES" = 1 ] && return 0 || return 1
  fi
  [ "$ASSUME_YES" = 1 ] && return 0
  local ans
  printf '%s  ? %s [Y/n] %s' "$C_B" "$1" "$C_0"
  read -r ans </dev/tty || return 1
  case "$ans" in n|N|no|NO) return 1 ;; *) return 0 ;; esac
}

# ---------- helpers ----------
find_adb() {
  local c
  for c in "${ADB_PATH:-}" "$(command -v adb 2>/dev/null)" \
           "${ANDROID_HOME:+$ANDROID_HOME/platform-tools/adb}" \
           "${ANDROID_SDK_ROOT:+$ANDROID_SDK_ROOT/platform-tools/adb}" \
           "$HOME/Library/Android/sdk/platform-tools/adb"; do
    if [ -n "$c" ] && [ -x "$c" ]; then ADB="$c"; return 0; fi
  done
  return 1
}

adb_q() { with_timeout "${ADB_TIMEOUT:-10}" "$ADB" "$@" 2>&1; }

adb_major() { "$1" version 2>/dev/null | sed -n 's/^Version \([0-9]*\)\..*/\1/p' | head -1; }

refresh_devices() {
  local out
  out=$(adb_q devices -l) || return 1
  printf '%s' "$out" | grep -q '^List of devices' || return 1
  WIFI_DEVICES=$(printf '%s\n' "$out" | sed '1d' | grep -v '^$' | grep -E '(_adb-tls-connect|[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+)' || true)
  USB_DEVICES=$(printf '%s\n' "$out" | sed '1d' | grep -v '^$' | grep -v '^\*' | grep -vE '(_adb-tls-connect|[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+)' || true)
  return 0
}

wifi_connected() { printf '%s\n' "$WIFI_DEVICES" | awk '$2=="device"' | grep -q .; }

refresh_services() {
  local out
  out=$(adb_q mdns services) || true
  CONNECT_SERVICES=$(printf '%s\n' "$out" | awk '$2 ~ /_adb-tls-connect/ {print $1"\t"$3}')
  PAIRING_SERVICES=$(printf '%s\n' "$out" | awk '$2 ~ /_adb-tls-pairing/ {print $1"\t"$3}')
}

# Is a service instance (name, ip:port) already an adb device in the "device" state?
service_connected() {
  printf '%s\n' "$WIFI_DEVICES" | awk -v n="$1" -v a="$2" '$2=="device" && (index($1, n".")==1 || $1==a) {f=1} END {exit !f}'
}

# Is the phone advertising at all, independent of adb's own discovery? Uses macOS Bonjour.
bonjour_sees() {
  [ -n "${ADB_DOCTOR_TEST_BONJOUR+x}" ] && { printf '%s' "$ADB_DOCTOR_TEST_BONJOUR"; return; }   # tests
  local tmp; tmp=$(mktemp)
  dns-sd -B "$1" local. >"$tmp" 2>&1 &
  local pid=$!
  sleep "${2:-3}"
  kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
  grep -E ' Add ' "$tmp" | awk '{print $NF}' | sort -u
  rm -f "$tmp"
}

# Resolve a Bonjour instance to IP:port with dns-sd (works even when adb's discovery is stale).
bonjour_resolve() {
  [ -n "${ADB_DOCTOR_TEST_RESOLVE+x}" ] && { printf '%s' "$ADB_DOCTOR_TEST_RESOLVE"; return; }   # tests
  local tmp hostport host port ip; tmp=$(mktemp)
  dns-sd -L "$1" "$2" local. >"$tmp" 2>&1 & local pid=$!
  sleep 2; kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
  hostport=$(sed -n 's/.*can be reached at \([^ ]*\) .*/\1/p' "$tmp" | head -1)
  [ -z "$hostport" ] && { rm -f "$tmp"; return 1; }
  host=${hostport%:*}; port=${hostport##*:}
  dns-sd -G v4 "$host" >"$tmp" 2>&1 & pid=$!
  sleep 2; kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
  ip=$(awk '/Add/ && $(NF-1) ~ /^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$/ {print $(NF-1); exit}' "$tmp")
  rm -f "$tmp"
  [ -n "$ip" ] && echo "$ip:$port"
}

mac_ipv4s() {
  # lines: iface ip netmask(hex)
  ifconfig 2>/dev/null | awk '/^[a-z0-9]+:/{i=$1; sub(":","",i)} /inet / && $2!="127.0.0.1"{print i, $2, $4}'
}

ip2int() { local IFS=.; set -- $1; echo $(( ($1<<24) + ($2<<16) + ($3<<8) + $4 )); }

same_subnet_iface() {
  # same_subnet_iface PHONE_IP -> prints the Mac interface and IP on the phone's subnet
  local phone; phone=$(ip2int "$1")
  mac_ipv4s | while read -r iface ip mask; do
    case "$mask" in 0x*) ;; *) continue ;; esac
    local m=$((mask)) mine; mine=$(ip2int "$ip")
    if [ $((mine & m)) = $((phone & m)) ]; then echo "$iface $ip"; break; fi
  done
}

tcp_probe() {
  # tcp_probe ip port -> open | refused | timeout
  [ -n "${ADB_DOCTOR_TEST_PROBE:-}" ] && { echo "$ADB_DOCTOR_TEST_PROBE"; return; }   # tests
  local out
  out=$(nc -z -G 3 -w 3 "$1" "$2" 2>&1); local rc=$?
  if [ $rc = 0 ]; then echo open
  elif printf '%s' "$out" | grep -qi refused; then echo refused
  else echo timeout; fi
}

first_service_addr() { printf '%s\n' "$1" | awk -F'\t' 'NF>=2{print $2; exit}'; }

valid_hostport() { printf '%s' "$1" | grep -Eq '^[0-9]{1,3}(\.[0-9]{1,3}){3}:[0-9]{1,5}$'; }

# Wait for adb's discovery to list a connect service (a fresh server needs a few seconds).
await_services() {
  local i
  for i in 1 2 3 4; do
    refresh_services
    [ -n "$CONNECT_SERVICES" ] && return 0
    sleep "${ADB_DOCTOR_TEST_WAIT:-2}"
  done
  return 1
}

# ---------- actions ----------
do_restart() {
  info "Restarting the adb server (this drops every adb connection on this Mac for a moment)"
  adb_q kill-server >/dev/null
  sleep 1
  if adb_q start-server | indent; then
    SERVER_RESTARTED=1
    fixed "adb server restarted"
    return 0
  fi
  bad "adb server did not start"; return 1
}

do_connect() {   # 0 connected, 3 refused/failed (see probe), 1 other
  local target="$1" out
  info "adb connect $target"
  out=$(ADB_TIMEOUT=15 adb_q connect "$target")
  printf '%s\n' "$out" | indent
  if printf '%s' "$out" | grep -qiE '^(connected to|already connected)'; then
    sleep 1; refresh_devices
    if wifi_connected; then fixed "Connected to $target"; return 0; fi
    warn "adb says connected, but the device is not ready yet (offline or unauthorized)"; return 1
  fi
  if printf '%s' "$out" | grep -qiE 'failed to connect|refused|cannot connect|failed to authenticate'; then return 3; fi
  return 1
}

# Explains why `adb connect` failed and records what fixes it.
explain_connect_failure() {
  local target="$1" probe
  probe=$(tcp_probe "${target%:*}" "${target#*:}")
  case "$probe" in
    open)
      bad "$target answers, but refused this Mac: the pairing is lost (or was never made)"
      next "Pair again: on the phone open Wireless debugging > Pair device with pairing code."
      NEEDS_PAIRING=1; PAIR_HINT=${target%:*} ;;
    refused)
      bad "$target refused the connection: the port changed (wireless debugging was toggled or the phone rebooted)"
      next "Restart the adb server to refresh the advertised port, or connect to the IP:port on the Wireless debugging screen."
      action restart; action manual_connect "${target%:*}:" ;;
    *)
      bad "No reply from $target: something between the Mac and the phone drops the traffic"
      next "See the network checks below (subnet, VPN, firewall, router client isolation)." ;;
  esac
  CONNECT_FAILED=1
}

do_pair() {
  local target="${1:-}" code out
  if [ -z "$target" ]; then
    refresh_services
    target=$(first_service_addr "$PAIRING_SERVICES")
    [ -n "$target" ] && info "Phone is advertising a pairing service at $target"
  fi
  if [ "$MACHINE" = 0 ]; then
    cat <<EOF
  On the phone: Settings > Developer options > Wireless debugging >
  "Pair device with pairing code". Keep that dialog open; it shows an IP:port and a 6-digit code.
EOF
  fi
  if [ -t 0 ]; then
    local entered
    printf '  Pairing IP:port%s: ' "${target:+ [$target]}"
    read -r entered
    [ -n "$entered" ] && target="$entered"
  fi
  if ! valid_hostport "$target"; then bad "Need the pairing address as IP:port (e.g. 192.168.0.9:37123)"; return 1; fi
  if [ -t 0 ]; then
    printf '  6-digit pairing code (hidden): '
    read -rs code; echo
  else
    read -r code   # from stdin (the Android Studio plugin pipes it here)
  fi
  code=$(printf '%s' "$code" | tr -cd '0-9')
  if [ ${#code} -ne 6 ]; then bad "The pairing code must be 6 digits"; code=""; return 1; fi
  info "adb pair $target"
  out=$(printf '%s\n' "$code" | ADB_TIMEOUT=20 adb_q pair "$target")
  code=""
  printf '%s\n' "$out" | sed 's/Enter pairing code: //' | indent
  if printf '%s' "$out" | grep -qi 'successfully paired'; then
    fixed "Paired with $target"
    # The phone advertises its connect port after pairing; adb usually auto-connects within seconds.
    local i c
    for i in 1 2 3 4 5; do
      sleep 2; refresh_devices
      wifi_connected && { ok "Device connected"; return 0; }
      refresh_services
      c=$(printf '%s\n' "$CONNECT_SERVICES" | awk -F'\t' -v ip="${target%:*}" 'index($2, ip":")==1 {print $2; exit}')
      [ -n "$c" ] && { do_connect "$c" && return 0; break; }
    done
    next "Paired. Now connect to the IP:port on the Wireless debugging screen (not the pairing port)."
    action manual_connect "${target%:*}:"
    return 0
  fi
  if printf '%s' "$out" | grep -qiE 'wrong password|failed'; then
    bad "Pairing failed: wrong or expired code. The code changes each time the pairing dialog opens."
  else
    bad "Pairing failed. Keep the phone's pairing dialog open and try again with the code it shows."
  fi
  return 1
}

do_usb_to_wifi() {
  refresh_devices
  local serial; serial=$(printf '%s\n' "$USB_DEVICES" | awk '$2=="device"{print $1; exit}')
  if [ -z "$serial" ]; then
    bad "No authorised USB device. Plug the phone in with a data cable and accept the 'Allow USB debugging' prompt."
    next "Samsung: if nothing shows up, turn off Settings > Security and privacy > Auto Blocker (it blocks USB commands)."
    return 1
  fi
  local ip
  ip=$(adb_q -s "$serial" shell ip -f inet addr show wlan0 | sed -n 's/.*inet \([0-9.]*\)\/.*/\1/p' | head -1)
  if [ -z "$ip" ]; then bad "Could not read the phone's Wi-Fi IP. Is the phone on Wi-Fi?"; return 1; fi
  info "Phone $serial is at $ip; switching adb to TCP port $TCP_PORT"
  adb_q -s "$serial" tcpip "$TCP_PORT" | indent
  sleep 2
  do_connect "$ip:$TCP_PORT" && { next "You can unplug the cable. This lasts until the phone reboots."; return 0; }
  bad "Could not connect over Wi-Fi even after adb tcpip. The network is blocking it (see the network checks)."
  return 1
}

# ---------- diagnosis ----------
check_adb() {
  step adb "adb binary"
  if ! find_adb; then
    bad "adb not found on PATH or in ~/Library/Android/sdk/platform-tools"
    next "Install Platform Tools: Android Studio > Settings > Languages & Frameworks > Android SDK > SDK Tools, or: brew install --cask android-platform-tools"
    return 2
  fi
  local major; major=$(adb_major "$ADB")
  ok "Using $ADB ($("$ADB" version | sed -n '2p'))"
  if [ -z "$major" ] || [ "$major" -lt "$MIN_ADB_MAJOR" ]; then
    bad "adb is too old for Wi-Fi pairing (need platform-tools $MIN_ADB_MAJOR+)"
    next "Update Platform Tools from the SDK Manager"
    return 1
  fi
  # Two different adb versions fighting over port 5037 keep killing each other's server.
  local others="" p v mine; mine=$("$ADB" version | sed -n 's/^Version //p')
  for p in $( { which -a adb 2>/dev/null; echo "$HOME/Library/Android/sdk/platform-tools/adb"; } | sort -u); do
    [ -x "$p" ] && [ "$p" != "$ADB" ] || continue
    v=$("$p" version 2>/dev/null | sed -n 's/^Version //p')
    [ -n "$v" ] && [ "$v" != "$mine" ] && others="$others $p($v)"
  done
  if [ -n "$others" ]; then
    warn "Other adb versions installed:$others"
    next "Mixed versions restart each other's server and drop devices. Keep one (Android Studio's) and remove the rest (e.g. brew uninstall android-platform-tools)."
  fi
  return 0
}

check_server() {
  step server "adb server"
  if refresh_devices; then
    ok "adb server is responding"
    return 0
  fi
  bad "adb server did not answer within 10 s (stale or wedged)"
  local holder; holder=$(lsof -nP -iTCP:5037 -sTCP:LISTEN 2>/dev/null | awk 'NR>1{print $1" (pid "$2")"}' | sort -u | tr '\n' ' ')
  [ -n "$holder" ] && info "Port 5037 is held by: $holder"
  if confirm "Restart the adb server?"; then do_restart && refresh_devices && return 0; fi
  next "Restart the adb server (adb kill-server && adb start-server)."
  action restart
  return 1
}

check_existing_devices() {
  step devices "Devices adb already knows"
  if [ -z "$WIFI_DEVICES$USB_DEVICES" ]; then info "No devices attached"; return 1; fi
  local line serial state model
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    serial=$(echo "$line" | awk '{print $1}'); state=$(echo "$line" | awk '{print $2}')
    model=$(echo "$line" | sed -n 's/.*model:\([^ ]*\).*/\1/p' | tr '_' ' ')
    case "$state" in
      device)       ok "Connected over Wi-Fi: ${model:-$serial}" ;;
      offline)      warn "Offline over Wi-Fi: ${model:-$serial} (a stale connection after the phone slept or changed network)"
                    if confirm "Disconnect and reconnect $serial?"; then
                      adb_q disconnect "$serial" | indent; sleep 1
                      refresh_services
                      local c; c=$(first_service_addr "$CONNECT_SERVICES")
                      if [ -n "$c" ]; then do_connect "$c" || true; fi
                    else
                      next "Disconnect it (adb disconnect $serial) and connect again."
                      action reconnect "$serial"
                    fi ;;
      unauthorized) bad "Unauthorized over Wi-Fi: $serial"
                    next "Unlock the phone and accept the 'Allow wireless debugging' prompt. If none appears: Developer options > Revoke USB debugging authorisations, then pair again."
                    action pair "" ;;
      *)            warn "Wi-Fi device in state '$state': $serial" ;;
    esac
  done <<EOF
$WIFI_DEVICES
EOF
  if [ -n "$USB_DEVICES" ]; then
    info "USB device(s) attached:"; printf '%s\n' "$USB_DEVICES" | awk '{print $1" "$2}' | indent
    printf '%s\n' "$USB_DEVICES" | awk '$2=="unauthorized"' | grep -q . && \
      next "A USB device is unauthorized: unlock it and accept the 'Allow USB debugging' prompt."
  fi
  wifi_connected
}

check_mdns() {
  step discovery "Wi-Fi discovery (mDNS)"
  local chk; chk=$(adb_q mdns check)
  if printf '%s' "$chk" | grep -qiE 'unavailable|error|not available'; then
    bad "adb's mDNS backend is unavailable: $chk"
    next "Restart the adb server; if it persists, update Platform Tools."
    action restart
  else
    ok "adb mDNS backend: $chk"
  fi
  if await_services; then
    report_services
    return 0
  fi
  [ -n "$PAIRING_SERVICES" ] && { info "A pairing service is visible (the phone's pairing dialog is open):"; printf '%s\n' "$PAIRING_SERVICES" | indent; }

  warn "adb sees no phone advertising wireless debugging"
  info "Asking macOS Bonjour directly (3 s)..."
  local seen; seen=$(bonjour_sees _adb-tls-connect._tcp 3)
  if [ -n "$seen" ]; then
    warn "macOS can see the phone ($(one_line "$seen")) but adb cannot: adb's discovery is stale"
    local first resolved; first=$(printf '%s\n' "$seen" | head -1)
    resolved=$(bonjour_resolve "$first" _adb-tls-connect._tcp)
    [ -n "$resolved" ] && info "Bonjour resolves it to $resolved"
    if [ "$SERVER_RESTARTED" = 0 ] && confirm "Restart the adb server to refresh discovery?"; then
      do_restart
      if await_services; then fixed "Discovery is back"; report_services; return 0; fi
    else
      next "Restart the adb server to refresh discovery."
      action restart
    fi
    if [ -n "$resolved" ]; then
      CONNECT_SERVICES=$(printf '%s\t%s' "$first" "$resolved"); return 0   # let the connect step try it directly
    fi
    return 1
  fi
  bad "Nothing on this network advertises wireless debugging"
  next "On the phone: Developer options > Wireless debugging must be ON and show an IP. It switches itself off after a Wi-Fi change; toggle it off and on."
  next "If it is on, your network may block mDNS: connect by the IP:port shown on that screen."
  action enable_wireless_debugging
  action manual_connect ""
  if [ "$SERVER_RESTARTED" = 0 ] && confirm "Restart the adb server anyway (fixes stale discovery)?"; then
    do_restart
    if await_services; then fixed "Discovery is back"; report_services; return 0; fi
  fi
  return 1
}

report_services() {
  local name addr
  while IFS="$(printf '\t')" read -r name addr; do
    [ -n "$addr" ] && ok "Found $name at $addr"
  done <<EOF
$CONNECT_SERVICES
EOF
}

check_connect() {
  step connect "Connect"
  local name addr tried=0 rc
  while IFS="$(printf '\t')" read -r name addr; do
    [ -z "$addr" ] && continue
    if service_connected "$name" "$addr"; then ok "$name is already connected ($addr)"; continue; fi
    tried=1
    if ! confirm "Run adb connect $addr?"; then
      next "Connect to $addr."
      action connect "$addr"
      continue
    fi
    do_connect "$addr"; rc=$?
    [ $rc = 3 ] && explain_connect_failure "$addr"
    [ $rc = 1 ] && CONNECT_FAILED=1
  done <<EOF
$CONNECT_SERVICES
EOF
  [ $tried = 0 ] && ok "Every advertised phone is connected"
  [ "$CONNECT_FAILED" = 0 ]
}

check_pairing() {
  step pairing "Pairing"
  if [ "$NEEDS_PAIRING" != 1 ]; then ok "No sign of a lost pairing"; return 0; fi
  local hint; hint=$(printf '%s\n' "$PAIRING_SERVICES" | awk -F'\t' -v ip="$PAIR_HINT" 'index($2, ip":")==1 {print $2; exit}')
  [ -z "$hint" ] && hint=$(first_service_addr "$PAIRING_SERVICES")
  if [ "$INTERACTIVE" = 1 ] && confirm "Pair now? You will need the phone in hand."; then
    do_pair "$hint" && return 0
  fi
  bad "This Mac must pair with the phone again (only you can read the code off the phone)"
  next "On the phone: Wireless debugging > Pair device with pairing code. Then enter its IP:port and 6-digit code."
  action pair "$hint"
  return 1
}

check_network() {
  step network "Network"
  local phone_ip="" target
  target=$(first_service_addr "$CONNECT_SERVICES"); [ -z "$target" ] && target=$(first_service_addr "$PAIRING_SERVICES")
  [ -n "$target" ] && phone_ip=${target%:*}
  [ -z "$phone_ip" ] && [ -n "$PAIR_HINT" ] && phone_ip=$PAIR_HINT

  local wifi_ip; wifi_ip=$(ipconfig getifaddr en0 2>/dev/null)
  if [ -n "$wifi_ip" ]; then ok "Mac Wi-Fi (en0): $wifi_ip"; else warn "Mac has no IPv4 address on en0 (Wi-Fi off, or on Ethernet?)"; fi
  local ssid; ssid=$(ipconfig getsummary en0 2>/dev/null | awk -F' : ' '/ SSID :/{print $2; exit}')
  [ -n "$ssid" ] && info "Mac Wi-Fi network: $ssid (the phone must be on the same one)"

  if [ -n "$phone_ip" ]; then
    local match; match=$(same_subnet_iface "$phone_ip")
    if [ -n "$match" ]; then ok "Phone $phone_ip is on the same subnet as the Mac ($match)"
    else
      bad "Phone $phone_ip is not on any of this Mac's subnets"
      next "Join both to the same Wi-Fi network (guest networks and separate 2.4/5 GHz names are often different subnets)."
    fi
    if ping -c 1 -t 2 "$phone_ip" >/dev/null 2>&1; then ok "Phone answers ping"
    else warn "Phone does not answer ping (some phones never do; together with a connect timeout it points to client isolation)"; fi
  else
    info "Phone IP unknown (nothing advertised); subnet check skipped."
  fi

  local vpn; vpn=$(scutil --nc list 2>/dev/null | grep -i '(Connected)' | sed 's/^ *//')
  local tun; tun=$(ifconfig 2>/dev/null | awk '/^[a-z0-9]+:/{i=$1; sub(":","",i)} /inet / && i ~ /^utun/ {print i" "$2}')
  if [ -n "$vpn$tun" ]; then
    warn "VPN / tunnel active:"; { printf '%s\n' "$vpn"; printf '%s\n' "$tun"; } | indent
    next "VPNs often route or block LAN traffic and mDNS. Disconnect it (or allow local network access in its settings) and run the doctor again."
  else
    ok "No VPN tunnel with an IPv4 address"
  fi

  local fw=/usr/libexec/ApplicationFirewall/socketfilterfw
  if [ -x "$fw" ]; then
    local g b
    g=$($fw --getglobalstate 2>/dev/null); b=$($fw --getblockall 2>/dev/null)
    if printf '%s' "$b" | grep -qiE 'enabled|blocking all'; then
      bad "macOS firewall blocks all incoming connections (this kills mDNS replies)"
      next "System Settings > Network > Firewall > Options: turn off 'Block all incoming connections'."
      action firewall_settings
    elif printf '%s' "$g" | grep -qi enabled; then
      info "macOS firewall is on. Usually fine; if discovery fails, allow 'adb' in Firewall > Options."
    else
      ok "macOS firewall is off"
    fi
  fi
  return 0
}

check_permissions() {
  step permission "macOS Local Network permission"
  info "macOS asks per app before it may talk to devices on your LAN. A denied app sees no phones and cannot connect."
  next "System Settings > Privacy & Security > Local Network: turn ON Android Studio and your terminal app."
  action local_network
  if [ "$INTERACTIVE" = 1 ] && confirm "Open that settings page now?"; then
    open "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork" 2>/dev/null
  fi
  return 0
}

check_router() {
  step router "Router"
  info "If the subnet matches and there is no VPN but the phone still times out or never appears, the router probably isolates Wi-Fi clients."
  next "Turn off AP/client isolation (common on guest and office networks), put the Mac on the phone's hotspot, or use USB below."
  return 0
}

check_usb() {
  step usb "USB fallback"
  if printf '%s\n' "$USB_DEVICES" | awk '$2=="device"' | grep -q .; then
    info "A USB device is attached; it can be switched to Wi-Fi on port $TCP_PORT (adb tcpip)."
    action usb_to_wifi
    if [ "$INTERACTIVE" = 1 ] && confirm "Switch it to Wi-Fi now?"; then do_usb_to_wifi && return 0; fi
  else
    next "Plug the phone in by USB, then use USB to Wi-Fi (adb tcpip $TCP_PORT + adb connect)."
  fi
  return 1
}

result() {   # result connected|not_connected|no_adb TEXT
  if [ "$MACHINE" = 1 ]; then printf '@@result\t%s\t%s\n' "$1" "$(one_line "$2")"; return; fi
  case "$1" in
    connected) printf '\n%sResult:%s %s\n' "$C_OK$C_B" "$C_0" "$2" ;;
    *)         printf '\n%sResult:%s %s\n' "$C_BAD$C_B" "$C_0" "$2" ;;
  esac
}

diagnose() {
  if [ "$MACHINE" = 0 ]; then
    printf '%sadb-doctor %s%s, %s\n' "$C_B" "$VERSION" "$C_0" "$(date '+%Y-%m-%d %H:%M:%S')"
    [ "$INTERACTIVE" = 0 ] && [ "$APPLY_FIXES" = 0 ] && info "Read-only run. Add --fix to let it restart adb and connect."
  fi
  check_adb; local rc=$?
  [ $rc = 2 ] && { result no_adb "adb is not installed"; return 2; }
  [ $rc != 0 ] && { result not_connected "adb is too old"; return 1; }
  check_server || { result not_connected "The adb server is not responding"; return 1; }
  check_existing_devices
  local discovered=1
  check_mdns || discovered=0
  if [ $discovered = 1 ]; then check_connect; fi
  check_pairing
  refresh_devices
  if wifi_connected && [ "$NEEDS_PAIRING" = 0 ] && [ "$CONNECT_FAILED" = 0 ]; then
    local names; names=$(printf '%s\n' "$WIFI_DEVICES" | awk '$2=="device"' | sed -n 's/.*model:\([^ ]*\).*/\1/p' | tr '_' ' ' | paste -sd, - | sed 's/,/, /g')
    result connected "Connected over Wi-Fi${names:+: $names}. Android Studio lists it in the device picker."
    return 0
  fi
  check_network
  check_permissions
  check_router
  check_usb
  if wifi_connected; then
    result connected "A device is connected over Wi-Fi, but another needs attention (see above)."
    return 0
  fi
  if [ "$NEEDS_PAIRING" = 1 ]; then result not_connected "Pair this Mac with the phone again."
  elif [ $discovered = 0 ]; then result not_connected "No phone is advertising wireless debugging on this network."
  else result not_connected "The phone was found but could not be connected."; fi
  return 1
}

# Connected devices plus everything advertising, one tab-separated row each (always machine format).
list_devices() {
  refresh_devices || { printf '@@error\tadb server not responding\n'; return 1; }
  refresh_services
  local line serial state model transport
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    serial=$(echo "$line" | awk '{print $1}'); state=$(echo "$line" | awk '{print $2}')
    model=$(echo "$line" | sed -n 's/.*model:\([^ ]*\).*/\1/p' | tr '_' ' ')
    transport=usb
    printf '%s\n' "$WIFI_DEVICES" | awk -v s="$serial" '$1==s{f=1} END{exit !f}' && transport=wifi
    printf '@@device\t%s\t%s\t%s\t%s\n' "$serial" "$state" "$transport" "$model"
  done <<EOF
$WIFI_DEVICES
$USB_DEVICES
EOF
  local name addr c
  while IFS="$(printf '\t')" read -r name addr; do
    [ -z "$addr" ] && continue
    c=0; service_connected "$name" "$addr" && c=1
    printf '@@service\tconnect\t%s\t%s\t%s\n' "$name" "$addr" "$c"
  done <<EOF
$CONNECT_SERVICES
EOF
  while IFS="$(printf '\t')" read -r name addr; do
    [ -z "$addr" ] && continue
    printf '@@service\tpairing\t%s\t%s\t0\n' "$name" "$addr"
  done <<EOF
$PAIRING_SERVICES
EOF
}

# ---------- menu ----------
menu() {
  INTERACTIVE=1
  find_adb || { check_adb; return 2; }
  while true; do
    cat <<EOF

${C_B}adb-doctor${C_0}: wireless debugging troubleshooter
  1) Run the doctor (asks before each fix)
  2) Show devices
  3) Restart adb server
  4) Connect to the advertised device / an IP:port
  5) Pair with a pairing code
  6) USB fallback (adb tcpip $TCP_PORT)
  7) Open macOS Local Network settings
  q) Quit
EOF
    local choice; printf '> '; read -r choice || return 0
    case "$choice" in
      1) diagnose ;;
      2) adb_q devices -l; adb_q mdns services ;;
      3) do_restart ;;
      4) refresh_services; local d t; d=$(first_service_addr "$CONNECT_SERVICES")
         printf 'IP:port%s: ' "${d:+ [$d]}"; read -r t; t=${t:-$d}
         if valid_hostport "$t"; then do_connect "$t"; [ $? = 3 ] && explain_connect_failure "$t"; else bad "Need IP:port"; fi ;;
      5) do_pair ;;
      6) do_usb_to_wifi ;;
      7) open "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork" ;;
      q|Q) return 0 ;;
      *) echo "Pick 1-7 or q" ;;
    esac
  done
}

usage() { sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'; }

need_adb() { find_adb || { check_adb; exit 2; }; }

# ---------- main ----------
ARGS=()
for a in "$@"; do
  case "$a" in
    --no-color|--machine) ;;
    --fix) APPLY_FIXES=1 ;;
    --yes|-y) ASSUME_YES=1 ;;
    -h|--help) usage; exit 0 ;;
    --version) echo "$VERSION"; exit 0 ;;
    *) ARGS+=("$a") ;;
  esac
done
CMD="${ARGS[0]:-menu}"
ARG1="${ARGS[1]:-}"

case "$CMD" in
  menu) menu ;;
  diagnose) diagnose ;;
  devices) need_adb; list_devices ;;
  services) need_adb; list_devices | awk -F'\t' '$1=="@@service"{print $2"\t"$3"\t"$4}' ;;   # 1.x compatibility
  restart) need_adb; do_restart ;;
  connect)
    need_adb
    if [ -z "$ARG1" ]; then refresh_services; ARG1=$(first_service_addr "$CONNECT_SERVICES"); fi
    valid_hostport "$ARG1" || { bad "No advertised device; pass IP:port"; exit 1; }
    do_connect "$ARG1"; rc=$?
    [ $rc = 3 ] && explain_connect_failure "$ARG1"
    exit $rc ;;
  pair) need_adb; do_pair "$ARG1" ;;
  usb-to-wifi) need_adb; do_usb_to_wifi ;;
  disconnect)
    need_adb
    [ -n "$ARG1" ] || { bad "Pass the device serial"; exit 1; }
    adb_q disconnect "$ARG1" | indent; ok "Disconnected $ARG1" ;;
  *) usage; exit 1 ;;
esac
