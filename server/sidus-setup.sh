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
stopped_halfway=''

die() {
  printf '%s\n' "$@" >&2
  exit 1
}

# refuse_line <what is wrong…>
refuse_line() {
  printf 'The configuration line is not valid: %s\n' "$*" >&2
  echo "Nothing was changed. Copy the line from the panel again, and paste it as it is." >&2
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

  if getent passwd sidus >/dev/null; then
    is_our_user || die "This server already has a user named sidus, which was not created by Sidus Control." \
      "Nothing was changed. Rename or delete that user, then run this again."
  elif getent group sidus >/dev/null; then
    die "This server already has a group named sidus, which was not created by Sidus Control." \
      "Nothing was changed. If nothing uses it, delete it with: groupdel sidus"
  fi
}

is_our_user() {
  [[ $(getent passwd sidus | cut -d: -f6) == "$CONFIG_DIR" ]]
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
    getent passwd "$docker_user" >/dev/null || refuse_line "docker-user: this server has no user named $docker_user"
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
  local system='^/(etc|usr|bin|sbin|lib|lib64|boot|dev|proc|sys|run|root|tmp)(/|$)'
  [[ $apps_dir =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse_line "apps-dir must be a full path with only letters, digits and . _ - /"
  [[ $apps_dir/ != *//* && $apps_dir/ != */./* && $apps_dir != *..* ]] || refuse_line "apps-dir cannot contain //, /./ or .."
  [[ $apps_dir == /*/* ]] || refuse_line "apps-dir must be at least two levels deep, like /srv/apps"
  # The second check is for links, like /var/run
  if [[ $apps_dir =~ $system || $(realpath -m -- "$apps_dir") =~ $system ]]; then
    refuse_line "apps-dir cannot be in a system folder"
  fi
  [[ ! -e $apps_dir || -d $apps_dir ]] || refuse_line "apps-dir: $apps_dir exists and is not a folder"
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
  if [[ -z $apps_dir || -d $apps_dir ]]; then return; fi
  if [[ $docker != rootless ]]; then
    install -d "$apps_dir"
  elif parents_belong_to_root; then
    install -d -o "$docker_user" -g "$(id -g "$docker_user")" "$apps_dir"
  else
    # Whoever owns a parent folder could turn it into a link to a system folder: here root must not create anything
    runuser -u "$docker_user" -- mkdir -p -- "$apps_dir" ||
      die "Nothing was changed. Create $apps_dir yourself, owned by $docker_user, then run this again."
  fi
}

parents_belong_to_root() {
  local folder=$apps_dir
  while [[ $folder != / ]]; do
    folder=$(dirname "$folder")
    if [[ $(stat -c %u "$folder" 2>/dev/null) == [1-9]* ]]; then return 1; fi
  done
}

create_user() {
  if getent passwd sidus >/dev/null; then return; fi
  # '*' is a password that nobody can type. bash is needed because sshd runs the gate through the user's shell.
  useradd --system --user-group --no-create-home --home-dir "$CONFIG_DIR" --shell /bin/bash --password '*' \
    --comment "Sidus Control" sidus
}

install_all() {
  create_apps_dir # first: it is the only step that can fail because of the line
  stopped_halfway=yes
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
    put_file 0440 "$SUDOERS" echo "sidus ALL=(${docker_user:-root}) NOPASSWD: $CONTAINERS \"\""
  fi

  # Last, because from here on the panel can log in: whatever limits it must already be in place
  put_file 0644 "$CONFIG_DIR/.ssh/authorized_keys" \
    echo "restrict${from:+,from=\"$from\"} ssh-ed25519 $key sidus-control"
  stopped_halfway=''
}

remove_all() {
  local apps_dir=''
  if [[ ! -d $CONFIG_DIR ]] && ! is_our_user; then
    echo "Sidus Control is not installed on this server: there is nothing to remove."
    return
  fi
  if [[ -f $CONFIG_DIR/config ]]; then apps_dir=$(sed -n 's/^APPS_DIR=//p' "$CONFIG_DIR/config"); fi

  rm -rf "$CONFIG_DIR/.ssh" # first, so that the panel cannot log in again
  if is_our_user; then
    if pkill -KILL -u sidus; then sleep 1; fi
    userdel sidus
  fi
  rm -f "$SUDOERS" "$GATE" "$CONTAINERS" "$INSTALLED_COPY"
  rm -rf "$CONFIG_DIR" # last, so that an interrupted removal can be run again

  echo "Sidus Control was removed from this server."
  if [[ -n $apps_dir ]]; then echo "The apps folder was not touched: $apps_dir"; fi
}

on_exit() {
  rm -f "$unfinished_file"
  if [[ -n $stopped_halfway ]]; then
    echo "The setup stopped halfway. Solve the problem shown above and run it again, or undo it with --remove." >&2
  fi
}

main() {
  trap on_exit EXIT
  case "$*" in
    '' | --yes)
      check_requirements
      read_line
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
