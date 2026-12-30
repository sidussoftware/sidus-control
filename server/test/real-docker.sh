#!/bin/bash
# Installs on this machine, with a real Docker, and asks for the status over SSH from a container, as the panel does.
# It changes the machine: it installs the user sidus, reloads sshd and, for rootless, stops the system's Docker.
# Usage: server/test/real-docker.sh root|rootless   (on a GitHub runner, or with SIDUS_REAL_DOCKER=yes)
set -euo pipefail

mode=${1-}
[[ $mode == root || $mode == rootless ]] || { echo "usage: real-docker.sh root|rootless" >&2; exit 2; }
if [[ ${GITHUB_ACTIONS-} != true && ${SIDUS_REAL_DOCKER-} != yes ]]; then
  echo "This changes the machine it runs on. Use a disposable one, and set SIDUS_REAL_DOCKER=yes." >&2
  exit 1
fi
((EUID == 0)) || exec sudo SIDUS_REAL_DOCKER=yes bash "$0" "$@"

SERVER=$(cd "$(dirname "$0")/.." && pwd)
# shellcheck source=lib.sh
source "$SERVER/test/lib.sh"
cd /tmp # the users below cannot read the folder of the checkout

on_exit() {
  local code=$?
  if ((code != 0)); then
    journalctl -t sshd -n 30 --no-pager || true
    journalctl _SYSTEMD_USER_UNIT=docker.service -n 30 --no-pager || true # rootless Docker
    d ps -a || true
  fi
}
trap on_exit EXIT

# d <arguments…>: the Docker under test
d() { docker "$@"; }

# rootless Docker as Docker's documentation sets it up, for a user made for it
set_up_rootless() {
  local user=sidus-docker version uid
  if ! command -v dockerd-rootless-setuptool.sh >/dev/null || ! command -v newuidmap >/dev/null ||
    ! command -v slirp4netns >/dev/null; then
    if ! grep -rqs download.docker.com /etc/apt/sources.list /etc/apt/sources.list.d; then
      install -d -m 0755 /etc/apt/keyrings
      curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
      # shellcheck disable=SC1091
      echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc]" \
        "https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
        >/etc/apt/sources.list.d/docker.list
    fi
    apt-get update -qq
    version=$(dpkg-query -W -f='${Version}' docker-ce) # the same as the engine that is here
    DEBIAN_FRONTEND=noninteractive apt-get install -y -qq uidmap dbus-user-session slirp4netns \
      "docker-ce-rootless-extras=$version"
  fi
  # Ubuntu 24.04 lets only programs with an AppArmor profile create user namespaces; some packages bring one
  if [[ $(sysctl -n kernel.apparmor_restrict_unprivileged_userns 2>/dev/null) == 1 && ! -e /etc/apparmor.d/rootlesskit ]]; then
    printf '%s\n' 'abi <abi/4.0>,' 'include <tunables/global>' '' '/usr/bin/rootlesskit flags=(unconfined) {' \
      '  userns,' '  include if exists <local/rootlesskit>' '}' >/etc/apparmor.d/rootlesskit
    systemctl restart apparmor
  fi

  systemctl disable --now docker.socket docker.service
  rm -f /var/run/docker.sock
  # GitHub's runner sets these for its own user in /etc/environment, which gives them to the services of every user
  sed -i '/^XDG_\(RUNTIME_DIR\|CONFIG_HOME\)=/d' /etc/environment
  useradd --create-home --shell /bin/bash "$user"
  # The runner's /home has default ACLs; in the new home they would stop rootless Docker from copying volumes
  setfacl -R -b "/home/$user"
  uid=$(id -u "$user")
  loginctl enable-linger "$user"
  systemctl start "user@$uid"
  # A clean environment: the one of who runs this script can point to folders that the new user cannot use
  rootless=(runuser -u "$user" -- env -i "PATH=$PATH" "USER=$user" "HOME=/home/$user" "XDG_RUNTIME_DIR=/run/user/$uid"
    "DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$uid/bus" "DOCKER_HOST=unix:///run/user/$uid/docker.sock")
  "${rootless[@]}" dockerd-rootless-setuptool.sh install
  d() { "${rootless[@]}" docker "$@"; }
  docker_fields="docker=rootless docker-user=$user"
}

docker_fields="docker=root"
if [[ $mode == rootless ]]; then set_up_rootless; fi
d version
assert_eq cgroup2fs "$(stat -fc %T /sys/fs/cgroup)"
assert_eq 2 "$(d info --format '{{.CgroupVersion}}')"
containers=$(d ps -aq) # on its own line, so that a failing "d ps" stops the script
assert_eq "" "$containers"

[[ -e /etc/ssh/ssh_host_ed25519_key ]] || ssh-keygen -A
systemctl start ssh
host_ip=$(ip -4 route get 1.1.1.1 | sed -n 's/.* src \([^ ]*\).*/\1/p')
d network create sidus-test >/dev/null
subnet=$(d network inspect sidus-test --format '{{(index .IPAM.Config 0).Subnet}}')
# What a user would write: the network of the panel's container. With rootless Docker, sshd does not see that
# network, but one of the server's own addresses.
from=$subnet
if [[ $mode == rootless ]]; then from=$host_ip; fi
echo "server $host_ip, network of the containers $subnet, from=$from"

assert_eq 0 "$(status_of install_with "sidus1 key=$KEY role=apps $docker_fields apps-dir=/srv/apps from=$from")"
cat "$OUTPUT"

# No containers yet
out=$(status)
assert_valid "$out"
assert_json '.containers == [] and .containersError == null' "$out"

printf 'FROM alpine:3.22\nRUN apk add --no-cache openssh-client\n' | d build -q -t sidus-client - >/dev/null
password=not-in-the-status
d run -d --name db -e POSTGRES_PASSWORD=$password --health-cmd 'pg_isready -h 127.0.0.1 -U postgres' \
  --health-interval 5s postgres:17 >/dev/null
d run -d --name once --entrypoint sh postgres:17 -c 'exit 1' >/dev/null
d run -d --name loop --restart always --entrypoint sh postgres:17 -c 'exit 0' >/dev/null

# Healthy, and the other one just stopped again: Docker waits 12.8 s after the 8th time and longer after the next ones,
# so the answer cannot fall on the instant in which it runs
ready() {
  local state count finished
  [[ $(d inspect -f '{{.State.Health.Status}}' db) == healthy ]] || return 1
  read -r state count finished < <(d inspect -f '{{.State.Status}} {{.RestartCount}} {{.State.FinishedAt}}' loop)
  [[ $state == restarting ]] && ((count >= 8 && $(date +%s) - $(date -d "$finished" +%s) <= 2))
}
for _ in {1..90}; do
  if ready; then break; fi
  sleep 1
done
ready || fail "the containers are not ready"

# The panel: a container that has the key, and asks over SSH. It is in the list too.
panel_status() {
  # shellcheck disable=SC2016 # the container's shell expands $1
  d run -i --rm --name panel --network sidus-test sidus-client sh -c '
    umask 077
    cat >/tmp/key
    echo "the panel container is $(hostname -i)" >&2
    exec ssh -i /tmp/key -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null \
      -o LogLevel=ERROR -o ConnectTimeout=10 "sidus@$1" status' sh "$host_ip" </tmp/panel-key
}

cgroup=/sys/fs/cgroup$(sed -n 's/^0:://p' "/proc/$(d inspect -f '{{.State.Pid}}' db)/cgroup")
cpu_usec() { awk '$1 == "usage_usec" {print $2}' "$cgroup/cpu.stat"; }
cpu_before=$(cpu_usec)
out=$(panel_status) || fail "the panel cannot run status"
cpu_after=$(cpu_usec)
memory=$(d stats --no-stream --format '{{.MemUsage}}' db) # like "25.3MiB / 15.6GiB"
echo "status answer ($mode): $out"
echo "docker stats of db: $memory"
seen=$(journalctl -t sshd -g 'Accepted publickey for sidus' -o cat --no-pager | tail -n 1)
echo "sshd says: $seen"

assert_valid "$out"
[[ $out != *"$password"* ]] || fail "the status contains the password of the database"
assert_json ".role == \"apps\" and .docker == \"$mode\" and .containersError == null
  and ([.containers[].name] | sort) == [\"db\", \"loop\", \"once\", \"panel\"]" "$out"
# one <name> <jq filter>
one() { assert_json ".containers[] | select(.name == \"$1\") | $2" "$out"; }
one db '.state == "running" and .health == "healthy" and .restartCount == 0 and .memoryBytes > 0'
one once '.state == "exited" and .exitCode == 1 and .health == null and .restartCount == 0 and .memoryBytes == null'
one loop '.state == "restarting" and .health == null and .restartPolicy == "always" and .restartCount >= 8'

# The CPU time is the one of the cgroup, in nanoseconds; the memory is the one of "docker stats"
one db ".cpuNanos >= ${cpu_before}000 and .cpuNanos <= ${cpu_after}000"
memory=$(numfmt --from=iec-i "${memory%%B /*}")
one db "(.memoryBytes - $memory | fabs) <= 0.2 * $memory"

# from= is applied: root's sshd sees an address of the containers' network, and refuses the server itself
address=$(sed -n 's/.* from \([^ ]*\) port .*/\1/p' <<<"$seen")
if [[ $mode == root ]]; then
  [[ $address == "${subnet%.*.*}".* ]] || fail "sshd saw $address, not an address in $subnet"
  assert_eq 255 "$(status_of ssh_with /tmp/panel-key "sidus@$host_ip" status)"
else
  assert_eq "$host_ip" "$address"
fi

# --remove: nothing of ours stays, and Docker does not notice
snapshot() {
  pgrep -x dockerd
  d ps -aq --no-trunc | sort
  d inspect -f '{{.Name}} {{.State.Status}} {{.State.StartedAt}}' db once
}
before=$(snapshot)
assert_eq 0 "$(status_of /usr/local/sbin/sidus-setup --remove)"
assert_eq "$before" "$(snapshot)"
assert_fails getent passwd sidus
assert_fails getent group sidus
for path in /etc/sidus /etc/sudoers.d/sidus /etc/ssh/sshd_config.d/20-sidus.conf /usr/local/bin/sidus-gate \
  /usr/local/bin/sidus-containers /usr/local/sbin/sidus-setup; do
  [[ ! -e $path ]] || fail "$path exists"
done
echo "PASS real Docker ($mode)"
