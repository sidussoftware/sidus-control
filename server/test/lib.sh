# shellcheck shell=bash
# Helpers for the cases, which run as root inside a disposable container.
set -u

SERVER=${SERVER:-/server} # where the server folder is; only real-docker.sh changes it
SETUP=$SERVER/sidus-setup.sh
OUTPUT=/tmp/output

# A real key pair, so that the cases can also log in with it.
ssh-keygen -q -t ed25519 -N '' -f /tmp/panel-key
KEY=$(cut -d' ' -f2 /tmp/panel-key.pub)
# shellcheck disable=SC2034 # used by the cases
OK="sidus1 key=$KEY role=apps docker=root apps-dir=/srv/apps"

# install_with "<line>" [installer]: pastes the line, without asking for confirmation
install_with() {
  printf '%s\n' "$1" | bash "${2:-$SETUP}" --yes
}

# status_of <command…>: prints its exit code; its output goes to $OUTPUT
status_of() {
  "$@" >"$OUTPUT" 2>&1
  echo $?
}

# fail <reason>: ends the case, naming the line of the case (the outermost caller) that failed
fail() {
  echo "  $(basename "${BASH_SOURCE[-1]}"), line ${BASH_LINENO[-2]}: $1" >&2
  if [[ -s $OUTPUT ]]; then sed 's/^/  | /' "$OUTPUT" >&2; fi
  exit 1
}

# assert_eq <expected> <actual>
assert_eq() {
  [[ $1 == "$2" ]] || fail "expected '$1', got '$2'"
}

# assert_fails <command…>
assert_fails() {
  if "$@" >/dev/null 2>&1; then fail "should fail: $*"; fi
}

# assert_says <text>: the last command run with status_of printed it
assert_says() {
  grep -qF -- "$1" "$OUTPUT" || fail "the output does not contain '$1'"
}

# assert_untouched: the installer has not changed the server
assert_untouched() {
  local path
  if getent passwd sidus || getent group sidus; then fail "the sidus account exists"; fi
  for path in /etc/sidus /etc/sudoers.d/sidus /etc/ssh/sshd_config.d/20-sidus.conf /usr/local/bin/sidus-gate \
    /usr/local/bin/sidus-containers /usr/local/sbin/sidus-setup /srv/apps; do
    if [[ -e $path ]]; then fail "$path exists"; fi
  done
}

# ssh_with <key> <ssh arguments…>
ssh_with() {
  ssh -i "$1" -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR \
    -o ConnectTimeout=5 "${@:2}" </dev/null
}

# ssh_as_panel [ssh option…] <command>: logs in like the panel; 255 means that sshd refused the key
ssh_as_panel() {
  ssh_with /tmp/panel-key "${@:1:$#-1}" sidus@127.0.0.1 "${@: -1}"
}

# ---------- Somebody else who uses SSH on this server (cases 20 to 22) ----------

# The administrator's own settings. 10 comes before our 20-sidus.conf, so it is the hardest place for us.
ADMIN_CONF=/etc/ssh/sshd_config.d/10-admin.conf
# shellcheck disable=SC2034 # used by the cases
SIDUS_CONF=/etc/ssh/sshd_config.d/20-sidus.conf

# create_other: the user "other", who logs in with a key
create_other() {
  useradd --create-home other
  ssh-keygen -q -t ed25519 -N '' -f /tmp/other-key
  install -d -o other -m 0700 /home/other/.ssh
  install -o other -m 0600 /tmp/other-key.pub /home/other/.ssh/authorized_keys
  # Newer versions block an address for a while after some refused logins, which these cases cause on purpose
  install -d -m 0755 /run/sshd
  if sshd -T | grep -qi '^persourcepenalties'; then
    echo "PerSourcePenalties no" >/etc/ssh/sshd_config.d/00-test.conf
  fi
  admin_sets ''
}

# shellcheck disable=SC2120 # the cases pass lines
# admin_sets [line…]: replaces the administrator's settings, and loads them
admin_sets() {
  printf '%s\n' "$@" >"$ADMIN_CONF"
  reload_ssh
}

reload_ssh() {
  systemctl try-reload-or-restart ssh || fail "sshd does not load the settings of the test"
  sleep 1
}

can_login() {
  [[ $(ssh_with "/tmp/$1-key" "$1@127.0.0.1" id -un 2>&1) == "$1" ]] || fail "$1 cannot log in"
}

can_run_as_sidus() {
  [[ $(ssh_as_panel "$1") == '{"scriptVersion"'* ]] || fail "the panel cannot run $1"
}

# exit_as_sidus <command>: the gate says 64, sshd 255
exit_as_sidus() {
  ssh_as_panel "$1" >/dev/null 2>&1
  echo $?
}

effective_rules() {
  sshd -T -C "user=$1,host=x,addr=127.0.0.1,laddr=127.0.0.1,lport=22" | sort
}

# ---------- status (cases 30 to 32) ----------

# status: what the panel gets, without the SSH connection
status() {
  SSH_ORIGINAL_COMMAND=status runuser -u sidus -- /usr/local/bin/sidus-gate
}

# assert_valid <answer of status>
assert_valid() {
  jq -e --slurpfile schema "$SERVER/status.schema.json" -f "$SERVER/test/validate.jq" <<<"$1" >/dev/null ||
    fail "not valid for status.schema.json: $1"
}

# assert_json <jq filter> <answer of status>: the filter must be true
assert_json() {
  jq -e "$1" <<<"$2" >/dev/null || fail "not true: $1, for $2"
}

# fake_docker [mode…]: replaces the fake Docker with one in these modes, on $SOCKET
SOCKET=/var/run/docker.sock
fake_docker() {
  pkill -f fake-docker.py && sleep 0.2
  rm -f "$SOCKET"
  python3 /server/test/fake-docker.py "$SOCKET" "$@" >/dev/null 2>&1 &
  for _ in {1..50}; do
    if [[ -S $SOCKET ]]; then break; fi
    sleep 0.1
  done
  [[ -S $SOCKET ]] || fail "the fake Docker does not start"
  chmod 666 "$SOCKET"
}

# assert_unreachable <answer of status>: no containers, the reason, and the measures of the server
assert_unreachable() {
  assert_valid "$1"
  assert_json '.containers == [] and .containersError == "DOCKER_UNREACHABLE" and .memory.totalBytes > 0' "$1"
}

# assert_nothing_left: no process and no temporary file of sidus-containers
assert_nothing_left() {
  assert_fails pgrep -f 'sidus-containers|curl|read_container|collect'
  assert_eq "" "$(find /tmp -maxdepth 1 -name 'tmp.*')"
}
