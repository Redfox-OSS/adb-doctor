#!/bin/bash
# adb-doctor: troubleshoot Android wireless debugging (adb over Wi-Fi) on macOS.
#
#   adb-doctor.sh                 interactive menu
#   adb-doctor.sh diagnose        walk every check, report, change nothing
#   adb-doctor.sh diagnose --fix  same, but apply safe fixes (restart adb server, adb connect)
#   adb-doctor.sh restart         restart the adb server
#   adb-doctor.sh connect [HOST:PORT]
#   adb-doctor.sh pair [HOST:PORT]  pairing code is read from the terminal / stdin, never stored
#   adb-doctor.sh usb-to-wifi     switch a USB-connected phone to adb over Wi-Fi (adb tcpip 5555)
#   adb-doctor.sh services        list mDNS services adb can see (machine-readable)
#
# Options: --no-color, --yes (assume yes for fixes in the menu), -h/--help
# Exit codes for diagnose: 0 a Wi-Fi device is connected, 1 problem found, 2 adb missing.

set -u

VERSION="1.0.0"
MIN_ADB_MAJOR=30   # adb pair / mdns need platform-tools 30+
TCP_PORT=5555

# ---------- output ----------
USE_COLOR=1
[ -t 1 ] || USE_COLOR=0
[ -n "${NO_COLOR:-}" ] && USE_COLOR=0
[ -n "${ADB_DOCTOR_COLOR:-}" ] && USE_COLOR=1   # the IDE console renders ANSI colours
for a in "$@"; do [ "$a" = "--no-color" ] && USE_COLOR=0; done

if [ "$USE_COLOR" = 1 ]; then
  C_OK=$'\033[32m'; C_BAD=$'\033[31m'; C_WARN=$'\033[33m'; C_INFO=$'\033[36m'; C_B=$'\033[1m'; C_0=$'\033[0m'
else
  C_OK=""; C_BAD=""; C_WARN=""; C_INFO=""; C_B=""; C_0=""
fi

ok()    { printf '%s[ OK ]%s %s\n' "$C_OK" "$C_0" "$*"; }
bad()   { printf '%s[FAIL]%s %s\n' "$C_BAD" "$C_0" "$*"; }
warn()  { printf '%s[WARN]%s %s\n' "$C_WARN" "$C_0" "$*"; }
info()  { printf '%s[ .. ]%s %s\n' "$C_INFO" "$C_0" "$*"; }
fixed() { printf '%s[FIXD]%s %s\n' "$C_OK" "$C_0" "$*"; }
step()  { printf '\n%s== %s ==%s\n' "$C_B" "$*" "$C_0"; }
next()  { printf '%s  -> %s%s\n' "$C_B" "$*" "$C_0"; }
indent(){ sed 's/^/       /'; }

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
WIFI_DEVICES=""       # lines from `adb devices` for network serials
USB_DEVICES=""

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
  WIFI_DEVICES=$(printf '%s\n' "$out" | sed '1d' | grep -v '^$' | grep -E '(_adb-tls-connect|[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+)' || true)
  USB_DEVICES=$(printf '%s\n' "$out" | sed '1d' | grep -v '^$' | grep ' usb:' || true)
  return 0
}

refresh_services() {
  local out
  out=$(adb_q mdns services) || true
  CONNECT_SERVICES=$(printf '%s\n' "$out" | awk '$2 ~ /_adb-tls-connect/ {print $1"\t"$3}')
  PAIRING_SERVICES=$(printf '%s\n' "$out" | awk '$2 ~ /_adb-tls-pairing/ {print $1"\t"$3}')
}

# Is the phone advertising at all, independent of adb's own discovery? Uses macOS Bonjour.
bonjour_sees() {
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
  # same_subnet_iface PHONE_IP -> prints iface/ip that shares the phone's subnet
  local phone; phone=$(ip2int "$1")
  mac_ipv4s | while read -r iface ip mask; do
    case "$mask" in 0x*) ;; *) continue ;; esac
    local m=$((mask)) mine; mine=$(ip2int "$ip")
    if [ $((mine & m)) = $((phone & m)) ]; then echo "$iface $ip"; break; fi
  done
}

tcp_probe() {
  # tcp_probe ip port -> open | refused | timeout
  local out
  out=$(nc -z -G 3 -w 3 "$1" "$2" 2>&1); local rc=$?
  if [ $rc = 0 ]; then echo open
  elif printf '%s' "$out" | grep -qi refused; then echo refused
  else echo timeout; fi
}

first_service_addr() { printf '%s\n' "$1" | awk -F'\t' 'NF>=2{print $2; exit}'; }

valid_hostport() { printf '%s' "$1" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+$'; }

# ---------- actions ----------
do_restart() {
  info "Restarting the adb server (this drops every adb connection on this Mac for a moment)"
  adb_q kill-server >/dev/null
  sleep 1
  if adb_q start-server | indent; then
    SERVER_RESTARTED=1
    sleep 3   # give mDNS discovery time to repopulate
    fixed "adb server restarted"
    return 0
  fi
  bad "adb server did not start"; return 1
}

do_connect() {
  local target="$1" out
  info "adb connect $target"
  out=$(ADB_TIMEOUT=15 adb_q connect "$target")
  printf '%s\n' "$out" | indent
  if printf '%s' "$out" | grep -qiE '^(connected to|already connected)'; then
    sleep 1; refresh_devices
    if printf '%s\n' "$WIFI_DEVICES" | grep -q " device "; then fixed "Connected to $target"; return 0; fi
    warn "adb says connected, but the device is not in the 'device' state yet"; return 1
  fi
  if printf '%s' "$out" | grep -qiE 'failed to connect|refused|cannot connect'; then return 3; fi
  return 1
}

do_pair() {
  local target="${1:-}" code out
  if [ -z "$target" ]; then
    refresh_services
    target=$(first_service_addr "$PAIRING_SERVICES")
    [ -n "$target" ] && info "Phone is advertising a pairing service at $target"
  fi
  cat <<EOF
  On the phone: Settings > Developer options > Wireless debugging >
  "Pair device with pairing code". Keep that dialog open; it shows an IP:port and a 6-digit code.
EOF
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
  out=$(printf '%s\n' "$code" | ADB_TIMEOUT=20 adb_q pair "$target")
  code=""
  printf '%s\n' "$out" | sed 's/Enter pairing code: //' | indent
  if printf '%s' "$out" | grep -qi 'successfully paired'; then
    fixed "Paired with $target"
    sleep 2; refresh_services
    local c; c=$(first_service_addr "$CONNECT_SERVICES")
    if [ -n "$c" ]; then do_connect "$c" && return 0; fi
    refresh_devices
    printf '%s\n' "$WIFI_DEVICES" | grep -q " device " && { ok "Device connected"; return 0; }
    next "Paired. Now connect to the port shown on the Wireless debugging screen (not the pairing port): adb-doctor.sh connect IP:PORT"
    return 0
  fi
  bad "Pairing failed. The code expires when the dialog closes; open it again and use the fresh code."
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
  step "1. adb binary"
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
  step "2. adb server"
  if refresh_devices; then
    ok "adb server is responding"
    return 0
  fi
  bad "adb server did not answer within 10 s (stale or wedged)"
  if confirm "Restart the adb server?"; then do_restart && refresh_devices && return 0; fi
  next "Run: adb kill-server && adb start-server"
  return 1
}

check_existing_devices() {
  step "3. Devices adb already knows"
  if [ -z "$WIFI_DEVICES$USB_DEVICES" ]; then info "No devices attached"; return 1; fi
  local line serial state rc=1
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    serial=$(echo "$line" | awk '{print $1}'); state=$(echo "$line" | awk '{print $2}')
    case "$state" in
      device)       ok "Wi-Fi device connected: $serial"; rc=0 ;;
      offline)      warn "Wi-Fi device offline: $serial"
                    next "Usually a stale connection after the phone slept or changed network."
                    if confirm "Disconnect and reconnect $serial?"; then
                      adb_q disconnect "$serial" | indent; sleep 1
                      refresh_services
                      local c; c=$(first_service_addr "$CONNECT_SERVICES")
                      [ -n "$c" ] && do_connect "$c" && rc=0
                    fi ;;
      unauthorized) bad "Wi-Fi device unauthorized: $serial"
                    next "Unlock the phone and accept the 'Allow wireless debugging' prompt. If none appears: Developer options > Revoke USB debugging authorisations, then pair again." ;;
      *)            warn "Wi-Fi device in state '$state': $serial" ;;
    esac
  done <<EOF
$WIFI_DEVICES
EOF
  if [ -n "$USB_DEVICES" ]; then
    info "USB device(s) attached:"; printf '%s\n' "$USB_DEVICES" | indent
  fi
  return $rc
}

check_mdns() {
  step "4. mDNS discovery"
  local chk; chk=$(adb_q mdns check)
  if printf '%s' "$chk" | grep -qiE 'unavailable|error|not available'; then
    bad "adb's mDNS backend is unavailable: $chk"
    next "Restart the adb server; if it persists, update Platform Tools."
  else
    ok "adb mDNS backend: $chk"
  fi
  refresh_services
  # A freshly started server needs a moment to populate discovery.
  [ -z "$CONNECT_SERVICES" ] && { sleep 2; refresh_services; }
  if [ -n "$CONNECT_SERVICES" ]; then
    ok "Phone advertises wireless debugging:"; printf '%s\n' "$CONNECT_SERVICES" | indent
    return 0
  fi
  [ -n "$PAIRING_SERVICES" ] && { info "A pairing service is visible (pairing dialog is open):"; printf '%s\n' "$PAIRING_SERVICES" | indent; }

  warn "adb sees no _adb-tls-connect service"
  info "Asking macOS Bonjour directly (3 s)..."
  local seen; seen=$(bonjour_sees _adb-tls-connect._tcp 3)
  if [ -n "$seen" ]; then
    warn "macOS can see the phone ($seen) but adb cannot: adb's discovery is stale"
    local first resolved; first=$(printf '%s\n' "$seen" | head -1)
    resolved=$(bonjour_resolve "$first" _adb-tls-connect._tcp)
    [ -n "$resolved" ] && info "Bonjour resolves it to $resolved"
    if [ "$SERVER_RESTARTED" = 0 ] && confirm "Restart the adb server to refresh discovery?"; then
      do_restart; refresh_services
      [ -n "$CONNECT_SERVICES" ] && { ok "Discovery is back:"; printf '%s\n' "$CONNECT_SERVICES" | indent; return 0; }
    fi
    next "Run: adb kill-server && adb start-server"
    if [ -n "$resolved" ]; then
      CONNECT_SERVICES=$(printf '%s\t%s' "$first" "$resolved"); return 0   # let step 5 try it directly
    fi
    return 1
  fi
  bad "Nothing on this network advertises wireless debugging"
  next "On the phone: Developer options > Wireless debugging must be ON and show an IP. It turns itself off after a Wi-Fi change; toggle it off and on."
  if [ "$SERVER_RESTARTED" = 0 ] && confirm "Restart the adb server anyway (fixes stale discovery)?"; then
    do_restart; refresh_services
    [ -n "$CONNECT_SERVICES" ] && { ok "Discovery is back:"; printf '%s\n' "$CONNECT_SERVICES" | indent; return 0; }
  fi
  return 1
}

check_connect() {
  step "5. Connect to the advertised port"
  local target; target=$(first_service_addr "$CONNECT_SERVICES")
  [ -z "$target" ] && { info "Skipped: no advertised address"; return 1; }
  if ! confirm "Run adb connect $target?"; then
    next "Run: adb connect $target"; return 1
  fi
  do_connect "$target"; local rc=$?
  [ $rc = 0 ] && return 0
  if [ $rc = 3 ]; then
    local probe; probe=$(tcp_probe "${target%:*}" "${target#*:}")
    if [ "$probe" = open ]; then
      bad "The port is reachable but adb refused the TLS handshake: this Mac is not paired with the phone (pairing lost)"
      NEEDS_PAIRING=1
    elif [ "$probe" = refused ]; then
      bad "The phone refused the connection: the port changed (wireless debugging was toggled)"
      next "Restart the adb server to refresh the advertised port, or read the port off the Wireless debugging screen."
    else
      bad "No reply from $target: something on the network is dropping traffic (see network checks)"
    fi
  fi
  return 1
}

check_pairing() {
  step "6. Pairing"
  if [ "${NEEDS_PAIRING:-0}" != 1 ]; then info "Skipped: no sign of a lost pairing"; return 1; fi
  if [ "$INTERACTIVE" = 1 ] && confirm "Pair now? You will need the phone in hand."; then
    do_pair && return 0
  fi
  next "Pair again: phone > Wireless debugging > Pair device with pairing code, then run: adb-doctor.sh pair"
  return 1
}

check_network() {
  step "7. Network"
  local phone_ip="" target
  target=$(first_service_addr "$CONNECT_SERVICES"); [ -z "$target" ] && target=$(first_service_addr "$PAIRING_SERVICES")
  [ -n "$target" ] && phone_ip=${target%:*}

  local wifi_ip; wifi_ip=$(ipconfig getifaddr en0 2>/dev/null)
  if [ -n "$wifi_ip" ]; then ok "Mac Wi-Fi (en0): $wifi_ip"; else warn "Mac has no IPv4 address on en0 (Wi-Fi off, or on Ethernet?)"; fi
  local ssid; ssid=$(ipconfig getsummary en0 2>/dev/null | awk -F' : ' '/ SSID :/{print $2; exit}')
  [ -n "$ssid" ] && info "Mac Wi-Fi network: $ssid (the phone must be on the same one)"

  if [ -n "$phone_ip" ]; then
    local match; match=$(same_subnet_iface "$phone_ip")
    if [ -n "$match" ]; then ok "Phone $phone_ip is on the same subnet as the Mac ($match)"
    else
      bad "Phone $phone_ip is not on any of this Mac's subnets"
      next "Join both to the same Wi-Fi band/network (guest and 5 GHz/2.4 GHz SSIDs are often separate subnets)."
    fi
    if ping -c 1 -t 2 "$phone_ip" >/dev/null 2>&1; then ok "Phone answers ping"
    else warn "Phone does not answer ping (normal for some phones; with a timeout above it points to client isolation)"; fi
  else
    info "Phone IP unknown (nothing advertised); subnet check skipped. You can ping the IP shown on the phone's Wireless debugging screen."
  fi

  # VPN
  local vpn; vpn=$(scutil --nc list 2>/dev/null | grep -i 'Connected' | sed 's/^ *//')
  local tun; tun=$(ifconfig 2>/dev/null | awk '/^utun[0-9]+:/{i=$1} /inet /{if(i!=""){print i" "$2}} /^[a-z]/{if($1!~/^utun/)i=""}' | sed 's/://')
  if [ -n "$vpn$tun" ]; then
    warn "VPN / tunnel active:"; { printf '%s\n' "$vpn"; printf '%s\n' "$tun"; } | grep -v '^$' | indent
    next "VPNs often route or block LAN traffic and mDNS. Disconnect it (or allow local network access in its settings) and retry."
  else
    ok "No VPN tunnel with an IPv4 address"
  fi

  # Firewall
  local fw=/usr/libexec/ApplicationFirewall/socketfilterfw
  if [ -x "$fw" ]; then
    local g s b
    g=$($fw --getglobalstate 2>/dev/null); s=$($fw --getstealthmode 2>/dev/null); b=$($fw --getblockall 2>/dev/null)
    if printf '%s' "$b" | grep -qi 'enabled\|blocking all'; then
      bad "macOS firewall blocks all incoming connections (this kills mDNS replies)"
      next "System Settings > Network > Firewall > Options: turn off 'Block all incoming connections'."
    elif printf '%s' "$g" | grep -qi enabled; then
      info "macOS firewall is on ($(printf '%s' "$s" | tr -d '\n')). Usually fine; if discovery fails, allow 'adb' in Firewall > Options."
    else
      ok "macOS firewall is off"
    fi
  fi
  return 0
}

check_permissions() {
  step "8. macOS Local Network permission"
  info "macOS asks per app before it may talk to devices on your LAN. A denied app sees no mDNS and cannot connect."
  next "System Settings > Privacy & Security > Local Network: turn ON Android Studio and your terminal (Terminal / iTerm / Warp)."
  if [ "$INTERACTIVE" = 1 ] && confirm "Open that settings page now?"; then
    open "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork" 2>/dev/null
  fi
  return 0
}

print_router_hint() {
  step "9. Router"
  info "If the subnet matches, there is no VPN, and the phone still times out or never appears:"
  next "Your router may isolate Wi-Fi clients (AP/client isolation, common on guest and office networks). Turn it off, use a phone hotspot for the Mac, or fall back to USB below."
}

print_usb_hint() {
  step "10. USB fallback"
  if [ -n "$USB_DEVICES" ]; then
    info "A USB device is attached; adb-doctor.sh usb-to-wifi switches it to Wi-Fi on port $TCP_PORT."
    if [ "$INTERACTIVE" = 1 ] && confirm "Switch it to Wi-Fi now?"; then do_usb_to_wifi && return 0; fi
  else
    next "Plug the phone in by USB, then run: adb-doctor.sh usb-to-wifi (does adb tcpip $TCP_PORT + adb connect)."
  fi
  return 1
}

healthy() {
  printf '\n%sResult:%s a Wi-Fi device is connected. Android Studio should list it in the device picker.\n' "$C_OK$C_B" "$C_0"
}

diagnose() {
  printf '%sadb-doctor %s%s, %s\n' "$C_B" "$VERSION" "$C_0" "$(date '+%Y-%m-%d %H:%M:%S')"
  [ "$INTERACTIVE" = 0 ] && [ "$APPLY_FIXES" = 0 ] && info "Read-only run. Add --fix to let it restart adb and connect."
  NEEDS_PAIRING=0
  check_adb; local rc=$?; [ $rc = 2 ] && return 2; [ $rc != 0 ] && return 1
  check_server || return 1
  check_existing_devices && { healthy; return 0; }
  if check_mdns; then
    check_connect && { healthy; return 0; }
    check_pairing && { healthy; return 0; }
  fi
  check_network
  check_permissions
  print_router_hint
  print_usb_hint && { healthy; return 0; }
  printf '\n%sResult:%s not connected. Work through the first FAIL or WARN above.\n' "$C_BAD$C_B" "$C_0"
  return 1
}

# ---------- menu ----------
menu() {
  INTERACTIVE=1
  find_adb || { check_adb; return 2; }
  while true; do
    cat <<EOF

${C_B}adb-doctor${C_0}: wireless debugging troubleshooter
  1) Diagnose and fix (step by step, asks before each fix)
  2) Show devices and advertised services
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
         if valid_hostport "$t"; then do_connect "$t"; else bad "Need IP:port"; fi ;;
      5) do_pair ;;
      6) do_usb_to_wifi ;;
      7) open "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork" ;;
      q|Q) return 0 ;;
      *) echo "Pick 1-7 or q" ;;
    esac
  done
}

usage() { sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'; }

# ---------- main ----------
ARGS=()
for a in "$@"; do
  case "$a" in
    --no-color) ;;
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
  restart) find_adb || { check_adb; exit 2; }; do_restart ;;
  connect)
    find_adb || { check_adb; exit 2; }
    if [ -z "$ARG1" ]; then refresh_services; ARG1=$(first_service_addr "$CONNECT_SERVICES"); fi
    valid_hostport "$ARG1" || { bad "No advertised device; pass IP:port"; exit 1; }
    do_connect "$ARG1"; rc=$?; [ $rc = 3 ] && next "Refused or failed: the pairing is probably lost. Run: adb-doctor.sh pair"; exit $rc ;;
  pair) find_adb || { check_adb; exit 2; }; do_pair "$ARG1" ;;
  usb-to-wifi) find_adb || { check_adb; exit 2; }; do_usb_to_wifi ;;
  services)
    find_adb || exit 2; refresh_services
    printf '%s\n' "$CONNECT_SERVICES" | awk -F'\t' 'NF>=2{print "connect\t"$1"\t"$2}'
    printf '%s\n' "$PAIRING_SERVICES" | awk -F'\t' 'NF>=2{print "pairing\t"$1"\t"$2}' ;;
  *) usage; exit 1 ;;
esac
