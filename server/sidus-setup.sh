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

SCRIPT_VERSION=1
CONFIG_DIR=/etc/sidus # also the home of the sidus user: this is how we recognise the user as ours
SUDOERS=/etc/sudoers.d/sidus
GATE=/usr/local/bin/sidus-gate
CONTAINERS=/usr/local/bin/sidus-containers
INSTALLED_COPY=/usr/local/sbin/sidus-setup
# shortcut: the default place of the host key, read `sshd -T` if servers with another HostKey must be supported
HOST_KEY=/etc/ssh/ssh_host_ed25519_key.pub

# The fields of the configuration line, filled in by parse_line
key='' role='' docker='' docker_user='' apps_dir='' from=''
unfinished_file=''
stopped_halfway='' # what to tell the administrator if a tool fails now
line_refused=''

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
#!/bin/bash
# Installed by sidus-setup. The only program that the panel can run over SSH: it accepts "status" and nothing else.
set -euo pipefail

if [[ ${SSH_ORIGINAL_COMMAND-} != status ]]; then
  echo 'sidus-gate: the only accepted command is "status"' >&2
  exit 64
fi

echo '{"scriptVersion":1}'
GATE
}

containers_script() {
  cat <<'CONTAINERS'
#!/bin/bash
# Installed by sidus-setup. Lists the containers; runs as the Docker user, through sudo. Accepts no arguments.
set -euo pipefail

if (($# > 0)); then
  echo 'sidus-containers: no arguments are accepted' >&2
  exit 64
fi

echo '[]'
CONTAINERS
}

# ---------- Checks: none of these changes anything ----------

check_requirements() {
  local program version missing=()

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
  [[ -f $HOST_KEY ]] || die "This server has no ed25519 host key ($HOST_KEY). Create it with: ssh-keygen -A"

  refuse_other_sidus_user
  if ! is_our_user && getent group sidus >/dev/null; then
    die "This server already has a group named sidus, which was not created by Sidus Control." \
      "Nothing was changed. If nothing uses it, delete it with: groupdel sidus"
  fi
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
    die "$apps_dir now leads to a system folder ($folder). Nothing was changed."
  fi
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
  if getent passwd sidus >/dev/null; then return; fi
  # '*' is a password that nobody can type. bash is needed because sshd runs the gate through the user's shell.
  useradd --system --user-group --no-create-home --home-dir "$CONFIG_DIR" --shell /bin/bash --password '*' \
    --comment "Sidus Control" sidus
}

install_all() {
  create_apps_dir # first: it is the only step that can fail because of the line
  stopped_halfway="The setup stopped halfway. Solve the problem shown above and run it again, or undo it with --remove."
  install -d -o root -g root -m 0755 "$CONFIG_DIR" "$CONFIG_DIR/.ssh"
  create_user

  put_file 0755 "$GATE" gate_script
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

  # Last, because from here on the panel can log in: whatever limits it must already be in place
  put_file 0644 "$CONFIG_DIR/.ssh/authorized_keys" \
    echo "restrict${from:+,from=\"$from\"} ssh-ed25519 $key sidus-control"
  stopped_halfway=''
}

remove_all() {
  local apps_dir='' file ours=()
  refuse_other_sidus_user

  # Each file is recognised by its content, so that they are found also if the user and /etc/sidus are gone
  for file in "$SUDOERS" "$GATE" "$CONTAINERS" "$INSTALLED_COPY"; do
    if grep -qsF "Installed by sidus-setup" "$file"; then ours+=("$file"); fi
  done
  if [[ ! -d $CONFIG_DIR ]] && ! is_our_user && ((${#ours[@]} == 0)); then
    echo "Sidus Control is not installed on this server: there is nothing to remove."
    return
  fi
  if [[ -f $CONFIG_DIR/config ]]; then apps_dir=$(sed -n 's/^APPS_DIR=//p' "$CONFIG_DIR/config"); fi

  stopped_halfway="The removal stopped halfway. Solve the problem shown above and run it again."
  rm -rf "$CONFIG_DIR/.ssh" # first, so that the panel cannot log in again
  if is_our_user; then
    if pkill -KILL -u sidus; then sleep 1; fi
    userdel sidus
  fi
  rm -f "${ours[@]}"
  rm -rf "$CONFIG_DIR"
  stopped_halfway=''

  echo "Sidus Control was removed from this server."
  if [[ -n $apps_dir ]]; then echo "The apps folder was not touched: $apps_dir"; fi
}

on_exit() {
  local code=$?
  rm -f "$unfinished_file"
  if [[ -n $stopped_halfway ]]; then echo "$stopped_halfway" >&2; fi
  # A tool that failed ends the script with its own code, which could look like one of ours
  if ((code != 0)) && [[ -z $line_refused ]]; then exit 1; fi
}

main() {
  trap on_exit EXIT
  case "$*" in
    '' | --yes)
      check_requirements
      read_line
      if [[ $docker == root && -n $apps_dir && ! -d $apps_dir ]]; then
        only_root_can_change "$apps_dir" || ask_for_apps_dir
      fi
      show_summary
      warn_if_docker_is_missing
      if [[ $* != --yes ]]; then confirm; fi
      install_all
      echo "Done. The panel will show this fingerprint: compare the two before you accept it there."
      echo "Host fingerprint: $(ssh-keygen -l -E sha256 -f "$HOST_KEY" | cut -d' ' -f2)"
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
