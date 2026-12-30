#!/bin/bash
# Runs the installer tests on a real systemd + sshd, each case in a fresh container, as many at once as there are cores.
# Usage: server/test/run.sh <base image> [case]     e.g. server/test/run.sh debian:13 12-files
set -euo pipefail

base=${1:?usage: run.sh <base image> [case]}
server_dir=$(cd "$(dirname "$0")/.." && pwd)
image=sidus-server-test:${base//:/-}
container=
logs=

cleanup() {
  if [[ -n $container ]]; then docker rm -f "$container" >/dev/null; fi
  if [[ -n $logs ]]; then rm -rf "$logs"; fi
}
trap cleanup EXIT

docker build -q --build-arg BASE="$base" -t "$image" "$server_dir/test" >/dev/null

# All cases: each in its own run of this script, whose output is printed in one piece, in order
if [[ -z ${2-} ]]; then
  logs=$(mktemp -d)
  names=() pids=() failed=
  trap 'kill "${pids[@]}" 2>/dev/null; exit 1' INT TERM
  for file in "$server_dir"/test/cases/*.sh; do
    while (($(jobs -rp | wc -l) >= $(nproc))); do sleep 1; done
    names+=("$(basename "$file" .sh)")
    bash "$0" "$base" "${names[-1]}" >"$logs/${names[-1]}" 2>&1 &
    pids+=($!)
  done
  for i in "${!names[@]}"; do
    wait "${pids[i]}" || failed=yes
    cat "$logs/${names[i]}"
  done
  [[ -z $failed ]]
  exit
fi

name=$2
container=$(docker run -d --privileged --cgroupns=private --tmpfs /run --tmpfs /tmp \
  -v "$server_dir:/server:ro" "$image")
for _ in {1..30}; do
  state=$(docker exec "$container" systemctl is-system-running 2>/dev/null || true)
  if [[ $state == running || $state == degraded ]]; then break; fi
  sleep 1
done

if docker exec "$container" bash "/server/test/cases/$name.sh"; then
  echo "PASS $base $name"
else
  echo "FAIL $base $name"
  exit 1
fi
