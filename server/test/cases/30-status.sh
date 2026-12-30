#!/bin/bash
# status: the measures of the server, and the configuration.
source /server/test/lib.sh

assert_eq 0 "$(status_of install_with "sidus1 key=$KEY role=read-only docker=none")"

out=$(ssh_as_panel status) || fail "the panel cannot run status"
assert_valid "$out"
assert_json '.scriptVersion == 2 and .role == "read-only" and .docker == "none" and .appsDir == null
  and .containers == [] and .containersError == null' "$out"

meminfo() { echo $(($(awk -v key="$1:" '$1 == key {print $2}' /proc/meminfo) * 1024)); }
assert_eq "$(</proc/sys/kernel/hostname)" "$(jq -r .hostname <<<"$out")"
assert_eq "$(</proc/sys/kernel/random/boot_id)" "$(jq -r .bootId <<<"$out")"
assert_eq "$(nproc)" "$(jq .cores <<<"$out")"
assert_eq "$(meminfo MemTotal)" "$(jq .memory.totalBytes <<<"$out")"
assert_json '.memory.availableBytes > 0 and .memory.availableBytes < .memory.totalBytes' "$out"
# As in df, the space reserved for root is left out of the total
read -r used available < <(df -B1 --output=used,avail / | tail -n 1)
assert_json "(.disk.usedBytes - $used | fabs < 50000000)
  and (.disk.totalBytes - $used - $available | fabs < 50000000)" "$out"

# The clock and the CPU counters go on together
sleep 1
next=$(status)
assert_json ".[1].uptimeSeconds - .[0].uptimeSeconds >= 1 and .[1].cpu.totalTicks > .[0].cpu.totalTicks
  and .[1].cpu.idleTicks >= .[0].cpu.idleTicks and .[1].cpu.idleTicks <= .[1].cpu.totalTicks" "[$out,$next]"
read -r uptime _ </proc/uptime
assert_json "$uptime - .uptimeSeconds | . >= 0 and . < 3" "$next"

# Network. This container has no physical interface: the one of the default route counts
route=$(awk '$2 == "00000000" {print $1; exit}' /proc/net/route)
[[ -n $route ]] || fail "the test container has no default route"
before=$(<"/sys/class/net/$route/statistics/rx_bytes")
out=$(status)
assert_json ".network.rxBytes >= $before and .network.rxBytes <= $(<"/sys/class/net/$route/statistics/rx_bytes")" "$out"

# With physical interfaces, their sum and nothing else
mount -t tmpfs none /sys/class/net
for interface in eth0:100:10 eth1:200:20 docker0:4000:400; do
  IFS=: read -r name rx tx <<<"$interface"
  mkdir -p "/sys/class/net/$name/statistics"
  echo "$rx" >"/sys/class/net/$name/statistics/rx_bytes"
  echo "$tx" >"/sys/class/net/$name/statistics/tx_bytes"
  if [[ $name == eth* ]]; then mkdir "/sys/class/net/$name/device"; fi
done
assert_json '.network == {rxBytes: 300, txBytes: 30}' "$(status)"
umount /sys/class/net

# No route, a route that leads nowhere, an interface that has just gone: no counters, and the rest arrives
no_network() {
  out=$(status) || fail "status fails $1"
  assert_valid "$out"
  assert_json '.network == {rxBytes: 0, txBytes: 0}' "$out"
}
mount -t tmpfs none /sys/class/net
no_network "with an interface that has gone"
umount /sys/class/net
ip route del default
no_network "without a route"
ip route add unreachable default
no_network "with an unreachable route"

# The configuration is read, never executed
cp /etc/sidus/config /tmp/config
# shellcheck disable=SC2016 # it must reach the file as it is
printf '%s\n' 'touch /tmp/executed' 'EXTRA=$(touch /tmp/executed)' '' >>/etc/sidus/config
assert_valid "$(status)"
assert_fails test -e /tmp/executed
cp /tmp/config /etc/sidus/config

# A sudo that fails: the measures of the server arrive the same
assert_eq 0 "$(status_of install_with "$OK")"
rm /etc/sudoers.d/sidus
out=$(status 2>/dev/null)
assert_unreachable "$out"
assert_json '.role == "apps" and .docker == "root" and .appsDir == "/srv/apps"' "$out"
