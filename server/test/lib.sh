# shellcheck shell=bash
# Helpers for the cases, which run as root inside a disposable container.
set -u

SETUP=/server/sidus-setup.sh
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
  for path in /etc/sidus /etc/sudoers.d/sidus /usr/local/bin/sidus-gate /usr/local/bin/sidus-containers \
    /usr/local/sbin/sidus-setup /srv/apps; do
    if [[ -e $path ]]; then fail "$path exists"; fi
  done
}

# ssh_as_panel <command>: logs in like the panel; 255 means that sshd refused the key
ssh_as_panel() {
  ssh -i /tmp/panel-key -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null \
    sidus@127.0.0.1 "$1"
}
