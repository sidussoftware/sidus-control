#!/bin/bash
# When the SSH step cannot work, everybody still logs in as before, and the administrator is told why.
source /server/test/lib.sh
create_other
cp -p /etc/ssh/sshd_config /tmp/sshd_config

# refused <text>: the installer stops, and leaves the SSH settings as they were
refused() {
  local before after
  before=$(cat "$SIDUS_CONF" 2>/dev/null)
  assert_eq 1 "$(status_of install_with "$OK")"
  assert_says "$1"
  after=$(cat "$SIDUS_CONF" 2>/dev/null)
  assert_eq "$before" "$after"
  [[ -n $after || ! -e $SIDUS_CONF ]] || fail "$SIDUS_CONF is there"
  assert_eq "" "$(find /etc/ssh -name '.sidus*')"
  can_login other
}

# stub <program> <body>: comes before the real one; the installer uses the same PATH
stub() {
  printf '#!/bin/bash\n%s\n' "$2" >"/usr/local/sbin/$1"
  chmod 755 "/usr/local/sbin/$1"
}

# sshd does not read sshd_config.d. What the installer suggests solves it.
sed -i '/^Include/d' /etc/ssh/sshd_config
reload_ssh
refused "sshd does not read"
assert_fails test -e ~sidus/.ssh/authorized_keys
advice=$(grep -o "Include /etc.*" "$OUTPUT")
sed -i "1i $advice" /etc/ssh/sshd_config
assert_eq 0 "$(status_of install_with "$OK")"
can_run_as_sidus status

# The same when the panel's key is already there: it still cannot open a shell
sed -i '/^Include/d' /etc/ssh/sshd_config
reload_ssh
refused "sshd does not read"
assert_eq 64 "$(exit_as_sidus id)"
cp -p /tmp/sshd_config /etc/ssh/sshd_config
bash "$SETUP" --remove >/dev/null

# Settings that refuse sidus
for denied in "DenyUsers mallory sid*" "DenyGroups sidus"; do
  admin_sets "$denied"
  refused "${denied%% *}"
  assert_eq 255 "$(exit_as_sidus status)"
done
admin_sets "Match User !other,*" "AuthenticationMethods publickey,password"
refused "AuthenticationMethods publickey"
admin_sets "DenyUsers mallory" "DenyGroups mallory"
assert_eq 0 "$(status_of install_with "$OK")"
can_run_as_sidus status
bash "$SETUP" --remove >/dev/null
admin_sets

# not_loaded: the sshd that is running has forgotten our rules, so a key without limits opens a shell
not_loaded() {
  install -m 0644 /tmp/panel-key.pub ~sidus/.ssh/authorized_keys
  assert_eq sidus "$(ssh_as_panel "id -un")"
  rm ~sidus/.ssh/authorized_keys
}

# Something fails after our file is there: sshd cannot reload, a later step fails, Ctrl-C, the connection drops
# shellcheck disable=SC2016
stub systemctl '[[ $1 != try-* ]] || exit 1; exec /usr/bin/systemctl "$@"'
refused "could not load"
rm /usr/local/sbin/systemctl
stub visudo 'exit 1'
refused "sudo does not accept"
not_loaded
rm /usr/local/sbin/visudo

# Waits after sshd has loaded our file, only the first time
# shellcheck disable=SC2016
slow='/usr/bin/systemctl "$@"; code=$?
if [[ $1 == try-* && ! -e /tmp/waited ]]; then touch /tmp/waited; sleep 20; fi; exit $code'
press_ctrl_c() {
  { sleep 1; echo "$OK"; sleep 5; printf '\003'; sleep 5; } | script -qec "trap : INT; bash $SETUP --yes; echo code \$?" /dev/null
}
drop_connection() {
  install_with "$OK" &
  local pid
  sleep 5
  pid=$(pgrep -of "bash $SETUP --yes")
  pkill -HUP -P "$pid"
  kill -HUP "$pid"
  wait $!
}
for interrupt in press_ctrl_c drop_connection; do
  stub systemctl "$slow"
  rm -f /tmp/waited
  status_of "$interrupt" >/tmp/code
  test -e /tmp/waited || fail "$interrupt came too early"
  if [[ $interrupt == press_ctrl_c ]]; then assert_says "code 1"; else assert_eq 1 "$(cat /tmp/code)"; fi
  assert_says "stopped halfway"
  rm /usr/local/sbin/systemctl
  assert_fails test -e "$SIDUS_CONF"
  assert_fails test -e ~sidus/.ssh/authorized_keys
  not_loaded
  can_login other
done

# Run again with other settings: the file that worked comes back, and the panel still gets in
admin_sets "AllowUsers other"
assert_eq 0 "$(status_of install_with "$OK")"
admin_sets
stub visudo 'exit 1'
refused "sudo does not accept"
grep -q "^AllowUsers sidus" "$SIDUS_CONF" || fail "the previous file did not come back"
can_run_as_sidus status
rm /usr/local/sbin/visudo
bash "$SETUP" --remove >/dev/null

# The administrator had settings waiting with which sshd stops: they are told while they are still connected
systemctl disable --now ssh.socket 2>/dev/null
systemctl restart ssh
can_login other
echo "ListenAddress 192.0.2.77" >"$ADMIN_CONF"
assert_eq 1 "$(status_of install_with "$OK")"
assert_says "Keep this session open"
assert_fails test -e "$SIDUS_CONF"
rm "$ADMIN_CONF"
systemctl restart ssh
can_login other
