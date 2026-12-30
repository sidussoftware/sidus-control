#!/bin/bash
# --remove also undoes the SSH step, in an order in which the panel's key never opens a shell.
source /server/test/lib.sh
create_other

for base in "" "AllowUsers other"; do
  admin_sets "$base"
  before=$(effective_rules sidus)
  assert_eq 0 "$(status_of install_with "$OK")"
  echo data >/srv/apps/file
  assert_eq 0 "$(status_of bash "$SETUP" --remove)"
  assert_eq data "$(cat /srv/apps/file)"
  rm -r /srv/apps
  assert_untouched
  assert_eq "$before" "$(effective_rules sidus)"
  can_login other
  assert_eq 0 "$(status_of bash "$SETUP" --remove)"
  assert_says "not installed"
done

# It stops while the user is still there: the key is gone, the limits are not
assert_eq 0 "$(status_of install_with "$OK")"
printf '#!/bin/sh\nexit 8\n' >/usr/local/sbin/userdel
chmod 755 /usr/local/sbin/userdel
assert_eq 1 "$(status_of bash "$SETUP" --remove)"
assert_fails test -e /etc/sidus/.ssh
test -e "$SIDUS_CONF" || fail "the limits went away before the user"
rm /usr/local/sbin/userdel
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
rm -r /srv/apps
assert_untouched

# Only the sshd file is left
assert_eq 0 "$(status_of install_with "$OK")"
cp "$SIDUS_CONF" /tmp/
bash "$SETUP" --remove >/dev/null
rm -r /srv/apps
cp /tmp/20-sidus.conf "$SIDUS_CONF"
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_untouched

# The sshd settings have an error: everything is removed anyway, and sshd goes on running
assert_eq 0 "$(status_of install_with "$OK")"
echo "NoSuchOption yes" >"$ADMIN_CONF"
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_says "Warning"
rm -r /srv/apps
assert_untouched
can_login other
admin_sets

# Our files, but next to somebody else's /etc/sidus
assert_eq 0 "$(status_of install_with "$OK")"
userdel sidus
rm -r /etc/sidus /srv/apps
install -d /etc/sidus/.ssh
echo "somebody else's" | tee /etc/sidus/config >/etc/sidus/.ssh/config
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_eq "somebody else's" "$(cat /etc/sidus/config)"
assert_eq "somebody else's" "$(cat /etc/sidus/.ssh/config)"
rm -r /etc/sidus
assert_untouched
