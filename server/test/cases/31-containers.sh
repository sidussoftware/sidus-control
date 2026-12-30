#!/bin/bash
# status: the containers, from a fake Docker.
source /server/test/lib.sh

assert_eq 0 "$(status_of install_with "$OK")"

# No Docker: the measures of the server arrive the same
assert_unreachable "$(status)"

# A sidus-containers that never ends: the gate cannot signal it, but does not wait for it
cp -p /usr/local/bin/sidus-containers /tmp/sidus-containers
printf '%s\n' '#!/bin/sh' "trap '' TERM" 'sleep 25' >/usr/local/bin/sidus-containers
read -r before _ </proc/uptime
start=$SECONDS
out=$(ssh_as_panel status) || fail "the panel cannot run status"
((SECONDS - start <= 16)) || fail "status took $((SECONDS - start)) s"
assert_unreachable "$out"
# The clock of the server is read before the containers
assert_json ".uptimeSeconds - $before < 3" "$out"
pkill -x -f 'sleep 25'
cp -p /tmp/sidus-containers /usr/local/bin/sidus-containers

fake_docker empty
out=$(status)
assert_valid "$out"
assert_json '.containers == [] and .containersError == null' "$out"

fake_docker
out=$(status)
assert_valid "$out"
assert_json '.containersError == null and (.containers | length) == 6' "$out"
# one <name> <jq filter>
one() { assert_json ".containers[] | select(.name == \"$1\") | $2" "$out"; }

one kutt-app-1 '. == {id: ("0" * 63 + "1"), name: "kutt-app-1", project: "kutt", service: "app",
  image: "kutt/kutt:v3.2.6", state: "running", health: "healthy", exitCode: 0, restartPolicy: "unless-stopped",
  restartCount: 0, startedAt: "2026-12-08T10:00:00.123456789Z", cpuNanos: 123456789012, memoryBytes: 42000000}'
# No healthcheck, and the memory of cgroup v1
one kutt-db-1 '.health == null and .cpuNanos == 5000 and .memoryBytes == 20000000'
one kutt-worker-1 '.state == "exited" and .exitCode == 137 and .health == "unhealthy" and .cpuNanos == null
  and .memoryBytes == null and .startedAt != null'
one kutt-cron-1 '.state == "restarting" and .restartCount == 7 and .restartPolicy == "always" and .cpuNanos == null'
one plain '.health == null and .project == null and .service == null and .restartPolicy == "no"'
# shellcheck disable=SC2016 # the name must stay as it is
assert_json '.containers[] | select(.state == "created") | .name == "we\"ird $(id) `id` \\n nàme"
  and .project == "pro\"ject" and .service == "é" and .startedAt == null and .cpuNanos == null' "$out"

# Stopped between the list and the details: the statistics are not of a running container
fake_docker just-stopped
out=$(status)
one kutt-worker-1 '.state == "exited" and .cpuNanos == null and .memoryBytes == null'
one kutt-cron-1 '.cpuNanos == null and .memoryBytes == null'

# Each counter is there or not on its own; one that has just stopped has none
fake_docker partial
out=$(status)
assert_valid "$out"
one kutt-app-1 '.cpuNanos == 123456789012 and .memoryBytes == null'
one kutt-db-1 '.cpuNanos == null and .memoryBytes == 20000000'
one plain '.cpuNanos == null and .memoryBytes == null'

# Removed between the list and the details: left out. Between the details and the statistics: no counters
fake_docker gone
out=$(status)
assert_json '.containersError == null and (.containers | length) == 5 and all(.containers[]; .name != "kutt-worker-1")' "$out"
fake_docker gone-stats
out=$(status)
assert_valid "$out"
one kutt-app-1 '.cpuNanos == null and .memoryBytes == null and .state == "running"'

# Statistics that never arrive: only that container has none
fake_docker hang-stats
out=$(status)
assert_valid "$out"
one kutt-app-1 '.cpuNanos == null and .memoryBytes == null'
one kutt-db-1 '.cpuNanos == 5000'

# A list that cannot be complete is not given at all
for mode in broken garbage bad-id bad-id-newline; do
  fake_docker $mode
  assert_unreachable "$(status)"
done

# A Docker that hangs, or that is too slow only in all (4.5 s for the list, the details and the statistics)
for mode in hang slow; do
  fake_docker $mode
  start=$SECONDS
  out=$(status)
  ((SECONDS - start <= 15)) || fail "$mode: status took $((SECONDS - start)) s"
  assert_unreachable "$out"
  sleep 1
  assert_nothing_left
done

# 60 containers
fake_docker many
start=${EPOCHREALTIME/./}
out=$(status)
echo "status with 60 containers: $(((${EPOCHREALTIME/./} - start) / 1000)) ms, $(wc -c <<<"$out") bytes"
assert_valid "$out"
assert_json '(.containers | length) == 60 and all(.containers[]; .cpuNanos != null)' "$out"
assert_nothing_left

# Rootless Docker: its user reads it, on its own socket
pkill -f fake-docker.py
useradd --create-home deploy
SOCKET=/run/user/$(id -u deploy)/docker.sock
mkdir -p "${SOCKET%/*}"
assert_eq 0 "$(status_of install_with "sidus1 key=$KEY role=apps docker=rootless docker-user=deploy apps-dir=/srv/apps")"
assert_unreachable "$(status)"
rm -f /var/run/docker.sock
fake_docker
out=$(status)
assert_valid "$out"
assert_json '.docker == "rootless" and (.containers | length) == 6' "$out"
