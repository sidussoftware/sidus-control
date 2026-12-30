#!/bin/bash
# Runs the installer tests on a real systemd + sshd, each case in a fresh container.
# Usage: server/test/run.sh <base image> [case]     e.g. server/test/run.sh debian:13 12-files
set -euo pipefail

base=${1:?usage: run.sh <base image> [case]}
server_dir=$(cd "$(dirname "$0")/.." && pwd)
image=sidus-server-test:${base//:/-}
container=

cleanup() {
  if [[ -n $container ]]; then docker rm -f "$container" >/dev/null; fi
}
trap cleanup EXIT

docker build -q --build-arg BASE="$base" -t "$image" "$server_dir/test" >/dev/null

for file in "$server_dir"/test/cases/${2:-*}.sh; do
  name=$(basename "$file" .sh)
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
  cleanup
  container=
done
