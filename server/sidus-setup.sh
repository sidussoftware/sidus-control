#!/bin/bash
# Prepares this server for a Sidus Control panel, which can then only read the server's state.
#
#   sudo bash sidus-setup.sh             install, or change the configuration
#   sudo bash sidus-setup.sh --yes       the same, without asking for confirmation
#   sudo bash sidus-setup.sh --remove    remove everything it created, except the apps folder
#
# Exit codes: 0 done, 1 something on this server prevents it, 2 the configuration line is not valid.
#
# The configuration line comes from the panel and is not trusted: it is only ever compared and printed,
# never executed, and nothing is changed before every field has been checked.

set -euo pipefail
umask 022
export LC_ALL=C # so that [a-z] in the checks means these 26 letters only
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

SCRIPT_VERSION=2
CONFIG_DIR=/etc/sidus # also the home of the sidus user: this is how we recognise the user as ours
SUDOERS=/etc/sudoers.d/sidus
GATE=/usr/local/bin/sidus-gate
CONTAINERS=/usr/local/bin/sidus-containers
INSTALLED_COPY=/usr/local/sbin/sidus-setup
# The user and group numbers of sidus: system ones, far from 999 and the others that users inside containers have
FIRST_ID=600 LAST_ID=699
SSH_RULES=/etc/ssh/sshd_config.d/20-sidus.conf
OLD_SSH_RULES=/etc/ssh/sshd_config.d/.sidus.old # kept only during a run; sshd reads *.conf
DEFAULT_HOST_KEY=/etc/ssh/ssh_host_ed25519_key

# The fields of the configuration line, filled in by parse_line
key='' role='' docker='' docker_user='' apps_dir='' from=''
unfinished_file=''
stopped_halfway='' # what to tell the administrator if a tool fails now
line_refused=''
host_fingerprint=''
ssh_was_running='' # yes or no, before we touched it
ssh_changed='' # what to undo if the setup stops: "file", or "loaded" when sshd may also have read it

die() {
  printf '%s\n' "$@" >&2
  exit 1
}

# refuse_line <what is wrong…>
refuse_line() {
  printf 'The configuration line is not valid: %s\n' "$*" >&2
  echo "Nothing was changed. Copy the line from the panel again, and paste it as it is." >&2
  line_refused=yes
  exit 2
}

# ---------- The two programs installed on the server ----------

gate_script() {
  cat <<'GATE'
#!/bin/bash -p
# Installed by sidus-setup. The only program that the panel can run over SSH: it accepts "status" and nothing else.
# It is also the shell of the user sidus, so it ignores its arguments and reads only SSH_ORIGINAL_COMMAND.
# The panel may have chosen the environment: -p ignores BASH_ENV, SHELLOPTS and functions, the next line does the rest.
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
set -euo pipefail

if [[ ${SSH_ORIGINAL_COMMAND-} != status ]]; then
  echo 'sidus-gate: the only accepted command is "status"' >&2
  exit 64
fi

# Written by the installer and owned by root. Only the known keys are read, and nothing in it is executed.
declare -A config=()
while IFS='=' read -r name value; do
  case $name in SCRIPT_VERSION | ROLE | DOCKER | DOCKER_USER | APPS_DIR) config[$name]=$value ;; esac
done </etc/sidus/config

# The panel divides the difference of the CPU counters by that of the uptime, so these two are read together, and
# before the containers: a slow one must not move the moment of this reading against that of the others
read -r uptime _ </proc/uptime
read -r _ user nice system idle iowait irq softirq steal _ </proc/stat

containers='{"containers":[],"containersError":null}'
if [[ ${config[DOCKER]} != none ]]; then
  run_as=()
  if [[ ${config[DOCKER]} == rootless ]]; then run_as=(-u "${config[DOCKER_USER]}"); fi
  # sidus-containers stops itself after 12 s. If it or sudo hangs all the same, we stop waiting: we cannot signal
  # a process of another user, so there is no timeout command here. Its errors would keep the SSH connection open.
  IFS= read -r -t 14 containers < <(exec sudo -n "${run_as[@]}" /usr/local/bin/sidus-containers </dev/null 2>/dev/null) ||
    containers='{"containers":[],"containersError":"DOCKER_UNREACHABLE"}'
fi

read -r memory_total memory_available < <(awk '/^MemTotal:/ {t = $2} /^MemAvailable:/ {a = $2}
  END {printf "%.0f %.0f\n", t * 1024, a * 1024}' /proc/meminfo)
# The space reserved for root is left out of the total, as in the percentage of df: programs cannot write there
read -r disk_used disk_available < <(df -B1 --output=used,avail / | tail -n 1)

# The physical interfaces; where there is none, as in some virtual machines, the one of the default route
interfaces=()
for path in /sys/class/net/*; do
  if [[ -e $path/device ]]; then interfaces+=("${path##*/}"); fi
done
if ((${#interfaces[@]} == 0)); then
  # An unreachable or blackhole route has the interface "*"
  route=$(awk '$1 != "*" && $2 == "00000000" && $8 == "00000000" {print $7, $1}' /proc/net/route | sort -n | awk 'NR == 1 {print $2}')
  if [[ -z $route ]]; then # IPv6 only
    route=$(awk '$1 ~ /^0+$/ && $2 == "00" && $10 != "lo" {print $10; exit}' /proc/net/ipv6_route 2>/dev/null) || route=''
  fi
  if [[ -n $route ]]; then interfaces=("$route"); fi
fi
rx=0 tx=0
for name in "${interfaces[@]}"; do
  # An interface can disappear at any moment, as those of containers do
  if { read -r received <"/sys/class/net/$name/statistics/rx_bytes" &&
    read -r sent <"/sys/class/net/$name/statistics/tx_bytes"; } 2>/dev/null; then
    rx=$((rx + received))
    tx=$((tx + sent))
  fi
done

# The containers go to jq on its input, not on its command line, which other users can see
printf '%s\n' "$containers" | jq -c \
  --argjson scriptVersion "${config[SCRIPT_VERSION]}" --arg role "${config[ROLE]}" --arg docker "${config[DOCKER]}" \
  --arg appsDir "${config[APPS_DIR]}" --arg hostname "$(</proc/sys/kernel/hostname)" \
  --arg bootId "$(</proc/sys/kernel/random/boot_id)" --argjson cores "$(nproc)" --argjson uptimeSeconds "$uptime" \
  --argjson totalTicks "$((user + nice + system + idle + iowait + irq + softirq + steal))" \
  --argjson idleTicks "$((idle + iowait))" --argjson memoryTotal "$memory_total" \
  --argjson memoryAvailable "$memory_available" --argjson diskTotal "$((disk_used + disk_available))" --argjson diskUsed "$disk_used" \
  --argjson rxBytes "$rx" --argjson txBytes "$tx" \
  '{$scriptVersion, $role, $docker, appsDir: (if $role == "apps" then $appsDir else null end),
    $hostname, $bootId, $cores, $uptimeSeconds,
    cpu: {$totalTicks, $idleTicks},
    memory: {totalBytes: $memoryTotal, availableBytes: $memoryAvailable},
    disk: {totalBytes: $diskTotal, usedBytes: $diskUsed},
    network: {$rxBytes, $txBytes},
    containers, containersError}'
GATE
}

containers_script() {
  cat <<'CONTAINERS'
#!/bin/bash
# Installed by sidus-setup. Lists the containers; runs as the Docker user, through sudo. Accepts no arguments.
# What Docker knows about a container includes its passwords: only the fields chosen below leave this program.
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
umask 077

if (($# > 0)); then
  echo 'sidus-containers: no arguments are accepted' >&2
  exit 64
fi

socket=/var/run/docker.sock
if ((EUID != 0)); then socket=/run/user/$EUID/docker.sock; fi

# docker_get <path>: the answer of the Docker API, then its HTTP status
docker_get() {
  curl -q -s --max-time 5 --unix-socket "$socket" -w ' %{http_code}\n' "http://docker/$1" # -q: no .curlrc
}

# read_container <id> <whether it runs>
read_container() {
  {
    docker_get "containers/$1/json"
    if [[ $2 == true ]]; then
      # A container that has stopped in the meantime answers with a CPU time of 0 and no memory
      docker_get "containers/$1/stats?stream=false&one-shot=true" | jq -nc 'input | .memory_stats as $memory | {
          cpuNanos: (.cpu_stats.cpu_usage.total_usage | if . == 0 then null else . end),
          memoryBytes: (if $memory.usage == null then null
            else [$memory.usage - ($memory.stats.total_inactive_file // $memory.stats.inactive_file // 0), 0] | max end)
        }' || true
    fi
  } | jq -nc '[inputs] as [$details, $code, $stats]
      | if $code == 404 then empty # removed after the list
        elif $code != 200 then error("no details")
        else $details
          | (.Config.Labels // {}) as $labels
          | (.State.Status == "running") as $running
          | {
              id: .Id,
              name: (.Name | ltrimstr("/")),
              project: $labels["com.docker.compose.project"],
              service: $labels["com.docker.compose.service"],
              image: .Config.Image,
              state: .State.Status,
              health: (.State.Health.Status | if . == "none" or . == "" then null else . end),
              exitCode: .State.ExitCode,
              restartPolicy: (.HostConfig.RestartPolicy.Name | if . == null or . == "" then "no" else . end),
              restartCount: .RestartCount,
              startedAt: (.State.StartedAt | if . == null or startswith("0001-01-01") then null else . end),
              cpuNanos: (if $running then $stats.cpuNanos else null end),
              memoryBytes: (if $running then $stats.memoryBytes else null end)
            }
          # An object or a list in place of a value could carry anything with it
          | if all(.[]; type != "object" and type != "array") then . else error("bad type") end
        end'
}

# All containers at once, so that it takes little time and their counters are read close to each other
collect() {
  local list id running pid failed='' pids=()
  list=$(docker_get 'containers/json?all=1' | jq -nr 'input as $list | input as $code
      | if $code != 200 then error("no list") else $list[] end
      | if .Id | test("\\A[0-9a-f]{64}\\z") then "\(.Id) \(.State == "running")" else error("bad id") end')
  while read -r id running; do
    if [[ -z $id ]]; then continue; fi
    read_container "$id" "$running" >"$folder/$id" &
    pids+=($!)
  done <<<"$list"
  for pid in "${pids[@]}"; do
    wait "$pid" || failed=yes
  done
  [[ -z $failed ]] # never a list with holes, which would look complete
  shopt -s nullglob # no container, no file
  cat /dev/null "$folder"/* | jq -cs '{containers: ., containersError: null}'
}

folder=$(mktemp -d) # only the chosen fields are written there
trap 'rm -rf "$folder"' EXIT
export socket folder
export -f docker_get read_container collect

# 12 s in all; timeout also stops whatever is still running. The errors are dropped: they could quote Docker.
if result=$(timeout -k 1 12 bash -euo pipefail -c collect 2>/dev/null); then
  printf '%s\n' "$result"
else
  echo '{"containers":[],"containersError":"DOCKER_UNREACHABLE"}'
fi
CONTAINERS
}

# ---------- Checks: none of these changes anything ----------

check_requirements() {
  local program version path missing=()

  ((EUID == 0)) || die "This must run as root: sudo bash sidus-setup.sh"
  [[ -f ${BASH_SOURCE[0]-} ]] || die "Download sidus-setup.sh to a file first, then run it: sudo bash sidus-setup.sh"
  [[ -d /run/systemd/system ]] || die "This server does not run systemd, which Sidus Control needs."

  for program in sudo visudo curl jq sshd ssh-keygen; do
    command -v "$program" >/dev/null || missing+=("$program")
  done
  ((${#missing[@]} == 0)) || die "Missing on this server: ${missing[*]}. Install what is missing, then run this again."

  # Old versions do not know -V, but print their version in the error message
  version=$(sshd -V 2>&1 || true)
  if ! [[ $version =~ OpenSSH_([0-9]+)\.([0-9]+) ]] || ((BASH_REMATCH[1] * 100 + BASH_REMATCH[2] < 802)); then
    die "Sidus Control needs OpenSSH 8.2 or newer. Update OpenSSH, then run this again."
  fi

  refuse_other_sidus_user
  if ! is_our_user && getent group sidus >/dev/null; then
    die "This server already has a group named sidus, which was not created by Sidus Control." \
      "Nothing was changed. If nothing uses it, delete it with: groupdel sidus"
  fi
  for path in "$SUDOERS" "$GATE" "$CONTAINERS" "$INSTALLED_COPY" "$SSH_RULES"; do
    [[ ! -e $path ]] || is_our_file "$path" || refuse_other_path "$path"
  done
  [[ ! -e $CONFIG_DIR ]] || is_our_config_dir || refuse_other_path "$CONFIG_DIR"

  check_ssh
}

refuse_other_path() {
  die "This server already has $1, which was not created by Sidus Control." \
    "Nothing was changed. Move it somewhere else, then run this again."
}

is_our_file() {
  grep -qsF "Installed by sidus-setup" "$1"
}

# With the user deleted by hand, the folder is ours if our configuration is in it
is_our_config_dir() {
  is_our_user || grep -qs '^SCRIPT_VERSION=' "$CONFIG_DIR/config"
}

check_ssh() {
  local rules file fingerprint
  # sshd needs this folder also to check its settings; it is missing while ssh.socket waits for the first connection
  [[ -d /run/sshd ]] || install -d -m 0755 /run/sshd
  if ! sshd -t || ! rules=$(effective_ssh_rules sidus); then
    die "The SSH configuration of this server already has an error, shown above. Nothing was changed." \
      "Correct it, then run this again."
  fi
  [[ -d ${SSH_RULES%/*} ]] || explain_include
  check_not_denied "$rules" "Nothing was changed. "
  # sshd runs this file with /bin/sh, not with the user's shell, and before the gate
  # shellcheck disable=SC2016 # /bin/sh must expand BASH_VERSION, not this shell
  if [[ -e /etc/ssh/sshrc && -n $(env -i /bin/sh -c 'echo "${BASH_VERSION-}"') ]]; then
    die "This server has /etc/ssh/sshrc, and its /bin/sh is bash. Together they could let the panel run commands." \
      "Nothing was changed. Make /bin/sh a link to dash, or move /etc/ssh/sshrc away, then run this again."
  fi

  while read -r _ file; do
    # From the private key, as sshd does: the .pub file next to it may be an old one
    fingerprint=$(ssh-keygen -y -P '' -f "$file" 2>/dev/null | ssh-keygen -l -E sha256 -f - 2>/dev/null) || continue
    if [[ $fingerprint == *'(ED25519)' ]]; then
      host_fingerprint=$(cut -d' ' -f2 <<<"$fingerprint")
      return
    fi
  done < <(grep '^hostkey ' <<<"$rules")

  echo "SSH on this server uses no ed25519 host key. Nothing was changed. Create one with: ssh-keygen -A" >&2
  if ! grep -qxF "hostkey $DEFAULT_HOST_KEY" <<<"$rules"; then
    echo "Then add this line to the other HostKey lines of the SSH configuration: HostKey $DEFAULT_HOST_KEY" >&2
  fi
  die "Then run this again."
}

# effective_ssh_rules <user>: what sshd applies to a user who logs in, according to its files
effective_ssh_rules() {
  sshd -T -C "user=$1,host=x,addr=127.0.0.1,laddr=127.0.0.1,lport=22"
}

# check_not_denied <rules for sidus> [what to say first]
# shortcut: patterns for one address (sidus@192.0.2.1) are not looked at, because we do not know the panel's address
check_not_denied() {
  local name pattern
  while read -r name pattern; do
    # shellcheck disable=SC2053 # it is a pattern, for sshd too
    if [[ $name =~ ^deny(users|groups)$ && sidus == $pattern ]]; then
      if [[ $name == denyusers ]]; then name=DenyUsers; else name=DenyGroups; fi
      die "The SSH configuration of this server refuses the user sidus, because of: $name $pattern" \
        "${2-}Change that, then run this again."
    fi
  done <<<"$1"
}

explain_include() {
  # Only our file: other files in that folder could change how the administrator logs in
  die "sshd does not read ${SSH_RULES%/*}, where the limits for the panel must go." \
    "Create that folder if it is missing, add this as the first line of /etc/ssh/sshd_config, then run this again:" \
    "Include $SSH_RULES"
}

is_our_user() {
  [[ $(getent passwd sidus | cut -d: -f6) == "$CONFIG_DIR" ]]
}

refuse_other_sidus_user() {
  if getent passwd sidus >/dev/null && ! is_our_user; then
    die "This server already has a user named sidus, which was not created by Sidus Control." \
      "Nothing was changed. Rename or delete that user, then run this again."
  fi
}

read_line() {
  local line='' rest=''
  echo "Paste the configuration line shown by the panel, then press Enter:"
  read -r line || true # also drops the spaces around the line

  # Pasted text after the first line would be lost, or would answer the confirmation in place of the administrator
  IFS= read -r -t 0.5 -N 4096 rest || true
  [[ $rest =~ ^[[:space:]]{0,9}$ ]] || refuse_line "there is more text after it; it must be one line"
  parse_line "$line"
}

parse_line() {
  local line=$1 word name words
  local -A field=()

  [[ -n $line ]] || refuse_line "it is empty"
  ((${#line} <= 4000)) || refuse_line "it is too long" # terminals silently cut lines at 4095 characters
  [[ $line != *[[:cntrl:]]* ]] || refuse_line "it contains a tab or another control character"
  [[ $line != *'  '* ]] || refuse_line "there must be only one space between the fields"

  IFS=' ' read -r -a words <<<"$line"
  [[ ${words[0]} == sidus1 ]] || refuse_line "it must start with sidus1"

  for word in "${words[@]:1}"; do
    name=${word%%=*}
    case $name in
      key | role | docker | docker-user | apps-dir | from) ;;
      *) refuse_line "unknown field $(printf '%q' "$name")" ;; # %q: no control characters on the terminal
    esac
    [[ $word == *=* ]] || refuse_line "$name has no value"
    [[ -z ${field[$name]+set} ]] || refuse_line "$name is there twice"
    field[$name]=${word#*=}
  done
  for name in key role docker; do
    [[ -n ${field[$name]+set} ]] || refuse_line "$name is missing"
  done

  key=${field[key]}
  [[ $key =~ ^AAAAC3NzaC1lZDI1NTE5AAAAI[A-Za-z0-9+/]{43}$ ]] || refuse_line "key is not an ed25519 public key"

  role=${field[role]}
  [[ $role == apps || $role == read-only ]] || refuse_line "role must be apps or read-only"

  docker=${field[docker]}
  [[ $docker == root || $docker == rootless || $docker == none ]] || refuse_line "docker must be root, rootless or none"
  [[ $role != apps || $docker != none ]] || refuse_line "docker cannot be none when role is apps"

  if [[ $docker == rootless ]]; then
    [[ -n ${field[docker-user]+set} ]] || refuse_line "docker-user is missing; it is needed when docker is rootless"
    docker_user=${field[docker-user]}
    [[ $docker_user =~ ^[a-z_][a-z0-9_-]{0,31}$ ]] || refuse_line "docker-user is not a valid user name"
    getent passwd "$docker_user" >/dev/null || refuse_line "docker-user is $docker_user, but this server has no such user"
    [[ $docker_user != sidus && $(id -u "$docker_user") != 0 ]] || refuse_line "docker-user cannot be root or sidus"
  else
    [[ -z ${field[docker-user]+set} ]] || refuse_line "docker-user is only allowed when docker is rootless"
  fi

  if [[ $role == apps ]]; then
    [[ -n ${field[apps-dir]+set} ]] || refuse_line "apps-dir is missing; it is needed when role is apps"
    apps_dir=${field[apps-dir]%/}
    check_apps_dir
  else
    [[ -z ${field[apps-dir]+set} ]] || refuse_line "apps-dir is only allowed when role is apps"
  fi

  if [[ -n ${field[from]+set} ]]; then
    from=${field[from]}
    [[ $from =~ ^[0-9A-Fa-f.:/,]+$ ]] || refuse_line "from must be IP addresses or networks, separated by commas"
  fi
}

check_apps_dir() {
  [[ $apps_dir =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse_line "apps-dir must be a full path with only letters, digits and . _ - /"
  [[ $apps_dir/ != *//* && $apps_dir/ != */./* && $apps_dir != *..* ]] || refuse_line "apps-dir cannot contain //, /./ or .."
  [[ $apps_dir == /*/* ]] || refuse_line "apps-dir must be at least two levels deep, like /srv/apps"
  # The second check is for links, like /var/run
  if is_system_folder "$apps_dir" || is_system_folder "$(realpath -m -- "$apps_dir")"; then
    refuse_line "apps-dir cannot be in a system folder"
  fi
  [[ ! -e $apps_dir || -d $apps_dir ]] || refuse_line "apps-dir is $apps_dir, which exists and is not a folder"
}

is_system_folder() {
  [[ $1 =~ ^/(etc|usr|bin|sbin|lib|lib64|boot|dev|proc|sys|run|root|tmp)(/|$) ]]
}

# only_root_can_change <path>: every existing step of the path, also inside the links on the way, belongs to root
# and nobody else can write there. A user who controls one step could redirect the rest of the path.
only_root_can_change() {
  local step steps
  # namei prints one line for each step, like " drwxr-xr-x root root srv", and stops at the first missing one
  local safe='^ *(d.{4}-..-|l.{9})[^ ]* root |^ *[^ ]+ - No such file or directory$'
  mapfile -t steps < <(namei -mo -- "$1" 2>/dev/null)
  ((${#steps[@]} > 1)) || return 1
  for step in "${steps[@]:1}"; do
    [[ $step =~ $safe ]] || return 1
  done
}

ask_for_apps_dir() {
  die "Users other than root can change a part of the path to $apps_dir, so root does not create folders there." \
    "Nothing was changed. Create $apps_dir yourself, owned by ${docker_user:-root}, then run this again."
}

warn_if_docker_is_missing() {
  local socket=/var/run/docker.sock
  if [[ $docker == none ]]; then return; fi
  if [[ $docker == rootless ]]; then socket=/run/user/$(id -u "$docker_user")/docker.sock; fi
  if [[ ! -S $socket ]]; then
    echo "Warning: Docker is not running here ($socket does not exist)."
    echo "You can go on: the panel will show the containers when Docker runs."
  fi
}

confirm() {
  local answer=''
  printf 'Type yes to go on: '
  read -r answer || true
  [[ $answer == yes ]] || die "Nothing was changed."
}

show_summary() {
  echo
  echo "This server will be set up as follows:"
  echo "  Role:           $role"
  echo "  Docker:         $docker${docker_user:+, user $docker_user}"
  echo "  Apps folder:    ${apps_dir:-none}"
  echo "  Panel's key:    ssh-ed25519 $key"
  echo "  Accepted from:  ${from:-any address}"
  echo
}

# ---------- Changes ----------

# put_file <mode> <path> <command…>: writes the output of the command to the file, replacing it in one step.
# The temporary name starts with a dot, so sudo ignores it.
put_file() {
  unfinished_file=$(mktemp "$(dirname "$2")/.sidus.XXXXXX")
  "${@:3}" >"$unfinished_file"
  chown root:root "$unfinished_file"
  chmod "$1" "$unfinished_file"
  if [[ $2 == "$SUDOERS" ]]; then
    visudo -cqf "$unfinished_file" || die "sudo does not accept the new rule. $SUDOERS was not changed."
  fi
  mv -fT "$unfinished_file" "$2"
  unfinished_file=''
}

create_apps_dir() {
  local only_root='' folder
  if [[ -z $apps_dir ]]; then return; fi

  # Look again: a link on the way may have changed while the installer waited for the confirmation.
  # The order matters: when only root can change the path, what realpath then answers stays true.
  if only_root_can_change "$apps_dir"; then only_root=yes; fi
  folder=$(realpath -m -- "$apps_dir")
  if is_system_folder "$folder"; then
    die "$apps_dir now leads to a system folder. Nothing was changed."
  fi
  # A link to missing/../home/x stops the first check at "missing", but realpath goes on
  only_root_can_change "$folder" || only_root=''
  if [[ -d $apps_dir ]]; then return; fi

  if [[ -n $only_root ]]; then
    install -d -o "${docker_user:-root}" -g "$(id -g "${docker_user:-root}")" "$folder"
  elif [[ $docker == rootless ]]; then
    # With the rights of the Docker user, who so gets nothing that they could not create themselves
    runuser -u "$docker_user" -- mkdir -p -- "$apps_dir" || ask_for_apps_dir
  else
    ask_for_apps_dir
  fi
}

create_user() {
  # The gate is also the shell: sshd starts the forced command through the user's shell, and a normal one could run
  # what the panel puts in variables like BASH_ENV
  if getent passwd sidus >/dev/null; then
    [[ $(getent passwd sidus | cut -d: -f7) == "$GATE" ]] || usermod --shell "$GATE" sidus
    return
  fi
  # '*' is a password that nobody can type
  useradd --system --user-group --no-create-home --home-dir "$CONFIG_DIR" --shell "$GATE" --password '*' \
    -K SYS_UID_MIN=$FIRST_ID -K SYS_UID_MAX=$LAST_ID -K SYS_GID_MIN=$FIRST_ID -K SYS_GID_MAX=$LAST_ID \
    --comment "Sidus Control" sidus ||
    die "The user sidus was not created, for the reason shown above." \
      "It needs a free user and group number between $FIRST_ID and $LAST_ID."
}

# ssh_rules [line…]: everything is inside the Match, so nothing here can change how somebody else logs in.
# The last four lines are for servers whose own settings would keep the panel out, or let it choose the
# environment of the shell that starts the gate (AcceptEnv *).
ssh_rules() {
  cat <<RULES
# Installed by sidus-setup. The panel can only run sidus-gate.
Match User sidus
ForceCommand $GATE
PermitTTY no
DisableForwarding yes
PermitTunnel no
PubkeyAuthentication yes
AuthenticationMethods publickey
AuthorizedKeysFile $CONFIG_DIR/.ssh/authorized_keys
AcceptEnv LANG
RULES
  if (($# > 0)); then printf '%s\n' "$@"; fi
}

restrict_ssh() {
  local others rules allow=()
  others=$(effective_ssh_rules root)
  rm -f "$OLD_SSH_RULES"
  if [[ -e $SSH_RULES ]]; then cp -p "$SSH_RULES" "$OLD_SSH_RULES"; fi

  ssh_changed='file'
  put_file 0644 "$SSH_RULES" ssh_rules
  rules=$(effective_ssh_rules sidus)
  # Only where the server already limits who can log in
  if grep -q '^allowusers ' <<<"$rules"; then allow+=("AllowUsers sidus"); fi
  if grep -q '^allowgroups ' <<<"$rules"; then allow+=("AllowGroups sidus"); fi
  if ((${#allow[@]} > 0)); then
    put_file 0644 "$SSH_RULES" ssh_rules "${allow[@]}"
    rules=$(effective_ssh_rules sidus)
  fi

  sshd -t || die "sshd does not accept the limits for the panel, for the reason shown above." \
    "Correct that in the SSH configuration, then run this again."
  check_effective_rules "$rules"
  check_not_denied "$rules" # again: now the user exists, and a "Match Group" can apply
  [[ $(effective_ssh_rules root) == "$others" ]] ||
    die "On this server the limits for the panel would also change how others log in." \
      "Move the Include lines of the SSH configuration before every Match, then run this again."

  ssh_changed='loaded'
  load_ssh || die "sshd could not load the limits for the panel." \
    "Look for the reason with: journalctl -u ssh, correct it, then run this again."
}

# check_effective_rules <rules for sidus>: every line of our file counts, and nothing weakens it
check_effective_rules() {
  local name value
  if grep -qx 'forcecommand none' <<<"$1"; then explain_include; fi

  while read -r name value; do
    if [[ $name == '#' || $name == Match ]]; then continue; fi
    grep -qxF "${name,,} $value" <<<"$1" || die "Another Match in the SSH configuration of this server" \
      "comes first and also applies to the user sidus, who needs: $name $value" \
      "Exclude sidus from that Match, then run this again."
  done <"$SSH_RULES"

  # AcceptEnv is the only one of our lines to which another Match can add
  while read -r name value; do
    if [[ $name == acceptenv && ! $value =~ ^(LANG|LC_.*)$ ]]; then
      die "Another Match in the SSH configuration of this server lets the user sidus set variables: AcceptEnv $value" \
        "Exclude sidus from that Match, then run this again."
    fi
  done <<<"$1"
}

# load_ssh: makes sshd read its files again; who is connected stays connected
load_ssh() {
  local failed=''
  # Only the first time: when we undo, sshd may already have stopped because of us
  if [[ -z $ssh_was_running ]]; then
    if systemctl is-active -q ssh; then ssh_was_running=yes; else ssh_was_running=no; fi
  fi
  systemctl try-reload-or-restart ssh || failed=yes

  # With ssh.socket, sshd may start only when somebody connects. Where it was running, it restarts itself after systemctl
  # has answered, and stops for good if the administrator had changed, but not loaded, something that "sshd -t" does
  # not notice, like an address that this server does not have.
  if [[ $ssh_was_running == yes ]]; then
    sleep 2
    if ! systemctl is-active -q ssh && ! systemctl start ssh; then
      echo "SSH IS NOT RUNNING: it does not start with the settings of this server. Keep this session open," >&2
      echo "look for the reason with: journalctl -u ssh, correct it, and start it with: systemctl start ssh" >&2
      failed=yes
    fi
  fi
  [[ -z $failed ]]
}

undo_ssh() {
  if [[ -e $OLD_SSH_RULES ]]; then mv -fT "$OLD_SSH_RULES" "$SSH_RULES"; else rm -f "$SSH_RULES"; fi
  if [[ $ssh_changed == loaded ]]; then load_ssh; fi
  echo "The SSH configuration files are again as they were before." >&2
}

install_all() {
  create_apps_dir # first: it is the only step that can fail because of the line
  stopped_halfway="The setup stopped halfway. Solve the problem shown above and run it again, or undo it with --remove."
  put_file 0755 "$GATE" gate_script # before the user: it is their shell
  create_user # before the folder, which is recognised as ours by its user
  install -d -o root -g root -m 0755 "$CONFIG_DIR" "$CONFIG_DIR/.ssh"
  restrict_ssh

  put_file 0755 "$CONTAINERS" containers_script
  put_file 0755 "$INSTALLED_COPY" cat "${BASH_SOURCE[0]}"
  put_file 0644 "$CONFIG_DIR/config" printf '%s\n' "SCRIPT_VERSION=$SCRIPT_VERSION" "ROLE=$role" \
    "DOCKER=$docker" "DOCKER_USER=$docker_user" "APPS_DIR=$apps_dir"

  if [[ $docker == none ]]; then
    rm -f "$SUDOERS"
  else
    # "" means: without arguments
    put_file 0440 "$SUDOERS" printf '%s\n' "# Installed by sidus-setup" \
      "sidus ALL=(${docker_user:-root}) NOPASSWD: $CONTAINERS \"\""
  fi

  # Last, because from here on the panel can log in: whatever limits it must already be in place.
  # command= is for the day when somebody removes our sshd file: the key still cannot open a shell.
  # No signal can stop us between the key and ssh_changed='': undo_ssh would take the limits away and leave the key.
  trap '' INT TERM HUP PIPE
  put_file 0644 "$CONFIG_DIR/.ssh/authorized_keys" \
    echo "restrict,command=\"$GATE\"${from:+,from=\"$from\"} ssh-ed25519 $key sidus-control"
  ssh_changed=''
  stopped_halfway=''
}

# stop_sidus_processes: userdel refuses while one runs with sidus as its user, real (like sudo) or effective. A process
# of a container can have the same number: it has another root folder, userdel ignores it and we leave it alone.
stop_sidus_processes() {
  local pid found _
  # Again until none is left: one may have started another while we were looking
  for _ in {1..10}; do
    found=''
    for pid in $({ pgrep -u sidus; pgrep -U sidus; } | sort -u); do
      if [[ /proc/$pid/root -ef / ]]; then
        found+=" $pid"
        kill -KILL "$pid" 2>/dev/null || true # it may be gone already
      fi
    done
    if [[ -z $found ]]; then return; fi
    sleep 0.5
  done
  die "Processes of the user sidus do not stop:$found"
}

remove_all() {
  local apps_dir='' file our_dir='' ours=()
  refuse_other_sidus_user

  # Each file is recognised by its content, so that they are found also if the user and /etc/sidus are gone
  for file in "$SUDOERS" "$GATE" "$CONTAINERS" "$INSTALLED_COPY"; do
    if is_our_file "$file"; then ours+=("$file"); fi
  done
  if [[ -d $CONFIG_DIR ]] && is_our_config_dir; then our_dir=yes; fi
  if [[ -z $our_dir ]] && ! is_our_user && ! is_our_file "$SSH_RULES" && ((${#ours[@]} == 0)); then
    echo "Sidus Control is not installed on this server: there is nothing to remove."
    return
  fi
  if [[ -n $our_dir && -f $CONFIG_DIR/config ]]; then apps_dir=$(sed -n 's/^APPS_DIR=//p' "$CONFIG_DIR/config"); fi

  stopped_halfway="The removal stopped halfway. Solve the problem shown above and run it again."
  # First, so that the panel cannot log in again
  if [[ -n $our_dir ]]; then rm -rf "$CONFIG_DIR/.ssh"; fi
  if is_our_user; then
    stop_sidus_processes
    userdel sidus
  fi
  rm -f "${ours[@]}"
  if [[ -n $our_dir ]]; then rm -rf "$CONFIG_DIR"; fi
  # Last, so that the user was limited as long as it existed
  if is_our_file "$SSH_RULES"; then
    rm -f "$SSH_RULES"
    load_ssh || echo "Warning: SSH did not load its settings again, for the reason shown above." >&2
  fi
  stopped_halfway=''

  echo "Sidus Control was removed from this server."
  if [[ -n $apps_dir ]]; then echo "The apps folder was not touched: $apps_dir"; fi
}

on_exit() {
  local code=$?
  # From here on nothing may stop us: not another Ctrl-C, not a terminal that is gone, not a tool that fails
  trap '' INT TERM HUP PIPE
  set +e
  if [[ -n $ssh_changed ]]; then undo_ssh; fi
  rm -f "$unfinished_file" "$OLD_SSH_RULES"
  if [[ -n $stopped_halfway ]]; then echo "$stopped_halfway" >&2; fi
  # A tool that failed ends the script with its own code, which could look like one of ours
  if ((code != 0)) && [[ -z $line_refused ]]; then exit 1; fi
}

main() {
  local path
  trap on_exit EXIT
  trap 'exit 1' INT TERM HUP PIPE
  case "$*" in
    '' | --yes)
      check_requirements
      read_line
      if [[ $docker == root && -n $apps_dir && ! -d $apps_dir ]]; then
        for path in "$apps_dir" "$(realpath -m -- "$apps_dir")"; do
          only_root_can_change "$path" || ask_for_apps_dir
        done
      fi
      show_summary
      warn_if_docker_is_missing
      if [[ $* != --yes ]]; then confirm; fi
      install_all
      echo "Done. The panel will show this fingerprint: compare the two before you accept it there."
      echo "Host fingerprint: $host_fingerprint"
      ;;
    --remove)
      ((EUID == 0)) || die "This must run as root: sudo sidus-setup --remove"
      remove_all
      ;;
    *) die "Usage: sudo bash sidus-setup.sh [--yes | --remove]" ;;
  esac
}

# On the last line, so that a file which was downloaded only in part does nothing
main "$@"
