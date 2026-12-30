#!/bin/bash
# The panel can log in on servers with different SSH settings, can only run the gate, and nobody else notices anything.
source /server/test/lib.sh
create_other

# These two only say if the thing worked
tunnel_with() { ssh_with "$1" -W 127.0.0.1:22 "$2@127.0.0.1" >/dev/null 2>&1; }
tty_with() { ! ssh_with "$1" -tt "$2@127.0.0.1" status 2>&1 | grep -q "PTY allocation request failed"; }
tunnel_as_sidus() { tunnel_with /tmp/panel-key sidus; }
tty_as_sidus() { tty_with /tmp/panel-key sidus; }
reverse_tunnel_as_sidus() { ssh_as_panel -o ExitOnForwardFailure=yes -R 2222:127.0.0.1:22 status; }
tunnel_with /tmp/other-key other || fail "other should be able to open a tunnel"
tty_with /tmp/other-key other || fail "other should get a terminal"

only_the_gate() {
  local cmd
  can_run_as_sidus status
  for cmd in "" bash "status; id" "status \$(id)" "status extra"; do assert_eq 64 "$(exit_as_sidus "$cmd")"; done
  assert_eq 64 "$(status_of ssh_as_panel -s sftp)"
  assert_fails tunnel_as_sidus
  assert_fails reverse_tunnel_as_sidus
  assert_fails tty_as_sidus
}

# nothing_escapes [ssh option…]: variables with which a shell runs something before, or instead of, the gate
nothing_escapes() {
  # shellcheck disable=SC2016
  local run='$(touch /tmp/escaped)' sent
  sent=$(env BASH_ENV="$run" ENV="$run" SHELLOPTS=xtrace PS4="$run" PATH=/tmp/fake:"$PATH" \
    'BASH_FUNC_echo%%=() { touch /tmp/escaped; }' 'BASH_FUNC_set%%=() { touch /tmp/escaped; }' \
    'BASH_FUNC_export%%=() { touch /tmp/escaped; }' LC_ALL=C.UTF-8 \
    ssh -i /tmp/panel-key -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR \
    -o SendEnv='BASH_* ENV SHELLOPTS PS4 PATH LC_ALL' "$@" sidus@127.0.0.1 status </dev/null 2>&1)
  assert_fails test -e /tmp/escaped
  assert_valid "$sent" # the answer and nothing else
}

# install_on <admin's line…>: other keeps the same rules, and the panel gets in
install_on() {
  local before
  admin_sets "$@"
  before=$(effective_rules other)
  assert_eq 0 "$(status_of install_with "$OK")"
  assert_eq "$before" "$(effective_rules other)"
  can_run_as_sidus status
}

# Servers that limit who can log in, or do not
for base in "" "AllowUsers other" "AllowGroups other" $'AllowUsers other\nAllowGroups other'; do
  admin_sets "$base"
  can_login other
  install_on "$base"
  can_login other
  only_the_gate
  if [[ $base != *AllowUsers* ]]; then assert_fails grep -q '^AllowUsers' "$SIDUS_CONF"; fi
  if [[ $base != *AllowGroups* ]]; then assert_fails grep -q '^AllowGroups' "$SIDUS_CONF"; fi
  # Later the administrator removes the limit: ours must not become the only one
  admin_sets
  can_login other
  can_run_as_sidus status
  assert_eq 0 "$(status_of install_with "$OK")"
  assert_fails grep -q '^Allow' "$SIDUS_CONF"
  assert_eq 0 "$(status_of bash "$SETUP" --remove)"
done

# The limit is after our file, in a Match, or both
install_on "Match Address 127.0.0.0/8" "AllowUsers other"
can_login other
only_the_gate
cp -p /etc/ssh/sshd_config /tmp/sshd_config
printf '%s\n' "AllowUsers other" "Match LocalPort 22" "AllowGroups other" >>/etc/ssh/sshd_config
install_on
can_login other
only_the_gate
cp -p /tmp/sshd_config /etc/ssh/sshd_config

# The files of others in the same folder, read after ours, still apply to everybody
cat >/etc/ssh/sshd_config.d/50-cloud-init.conf <<'CONF'
PasswordAuthentication no
AllowUsers other
CONF
install_on
effective_rules other | grep -qx "passwordauthentication no" || fail "50-cloud-init.conf is no longer applied"
grep -q '^AllowUsers sidus' "$SIDUS_CONF" || fail "AllowUsers was not noticed"
can_login other
only_the_gate
rm /etc/ssh/sshd_config.d/50-cloud-init.conf

# Settings that would keep the panel out
install_on "AuthorizedKeysFile /etc/ssh/keys/%u .ssh/authorized_keys"
can_login other
install_on "AuthorizedKeysFile none"
install_on "AuthenticationMethods publickey,password"
install_on "PubkeyAuthentication no"

# The three limits work each on its own: the sshd file, the options in authorized_keys, the gate as the only shell
install_on "PermitTunnel yes" "AcceptEnv *"
usermod --shell /bin/bash sidus
cp -p ~sidus/.ssh/authorized_keys /tmp/authorized_keys
sed -i 's/^restrict[^ ]* //' ~sidus/.ssh/authorized_keys
only_the_gate
nothing_escapes
cp -p /tmp/authorized_keys ~sidus/.ssh/authorized_keys
mv "$SIDUS_CONF" /tmp/
admin_sets
only_the_gate
usermod --shell /usr/local/bin/sidus-gate sidus
sed -i 's/^restrict[^ ]* //' ~sidus/.ssh/authorized_keys
for cmd in "" id status; do assert_eq 64 "$(exit_as_sidus "$cmd")"; done
mv /tmp/20-sidus.conf "$SIDUS_CONF"

# A Match that the installer cannot see, because it is only for one address: the gate as shell is enough
install_on "Match Address 127.0.0.2" "AcceptEnv *"
nothing_escapes -b 127.0.0.2
can_login other
# Also where sh is bash: as the shell of sidus, it would run what SHELLOPTS and PS4 ask for
sh=$(readlink /bin/sh)
ln -sf bash /bin/sh
nothing_escapes -b 127.0.0.2
ln -sf "$sh" /bin/sh

# The fingerprint is the one that sshd shows, also with a key elsewhere and an old .pub file next to it
install -d -m 0700 /etc/ssh/own
ssh-keygen -q -t ed25519 -N '' -f /etc/ssh/own/key
cp /etc/ssh/ssh_host_ed25519_key.pub /etc/ssh/own/key.pub
install_on "HostKey /etc/ssh/ssh_host_rsa_key" "HostKey /etc/ssh/own/key"
shown=$(ssh-keyscan -t ed25519 127.0.0.1 2>/dev/null | ssh-keygen -lf - | cut -d' ' -f2)
assert_eq "Host fingerprint: ${shown:?}" "$(tail -n1 "$OUTPUT")"
