#!/bin/bash
# The installer can be run again, with the same line or another one, also after it was interrupted.
source /server/test/lib.sh

installed_files() {
  find /etc/sidus /etc/sudoers.d /etc/ssh/sshd_config.d /usr/local/bin /usr/local/sbin /srv -exec stat -c '%n %U:%G %a' {} + | sort
  find /etc/sidus /etc/sudoers.d /etc/ssh/sshd_config.d /usr/local/bin /usr/local/sbin -type f -exec sha256sum {} + | sort
  getent passwd sidus
}

# The same line, also from the installed copy
assert_eq 0 "$(status_of install_with "$OK")"
first=$(installed_files)
assert_eq 0 "$(status_of install_with "$OK")"
assert_eq "$first" "$(installed_files)"
assert_eq 0 "$(status_of install_with "$OK" /usr/local/sbin/sidus-setup)"
assert_eq "$first" "$(installed_files)"

# The shell of the user is put right, also while the panel is connected
runuser -u sidus -- sleep 60 &
sleep 1
for shell in /bin/bash /bin/sh; do
  usermod --shell "$shell" sidus
  assert_eq 0 "$(status_of install_with "$OK")"
  assert_eq "$first" "$(installed_files)"
done
pkill -u sidus

# An existing apps folder is left as it is
chmod 700 /srv/apps
echo data >/srv/apps/file
assert_eq 0 "$(status_of install_with "$OK")"
assert_eq 700 "$(stat -c %a /srv/apps)"

# Another line: nothing of the old one stays, except the apps folder
ssh-keygen -q -t ed25519 -N '' -f /tmp/new-key
NEW_KEY=$(cut -d' ' -f2 /tmp/new-key.pub)
assert_eq 0 "$(status_of install_with "sidus1 key=$NEW_KEY role=read-only docker=none")"
assert_eq "restrict,command=\"/usr/local/bin/sidus-gate\" ssh-ed25519 $NEW_KEY sidus-control" "$(cat ~sidus/.ssh/authorized_keys)"
assert_fails test -e /etc/sudoers.d/sidus
assert_eq "SCRIPT_VERSION=2
ROLE=read-only
DOCKER=none
DOCKER_USER=
APPS_DIR=" "$(cat /etc/sidus/config)"
assert_eq data "$(cat /srv/apps/file)"

# A wrong line changes nothing of what is installed
before=$(installed_files)
assert_eq 2 "$(status_of install_with "$OK extra=1")"
assert_eq "$before" "$(installed_files)"

# Interrupted: the user is not there yet, or most files are missing
userdel sidus
assert_eq 0 "$(status_of install_with "$OK")"
rm -r /etc/sidus /etc/sudoers.d/sidus /usr/local/bin/sidus-gate
assert_eq 0 "$(status_of install_with "$OK")"
chmod 755 /srv/apps
rm /srv/apps/file
assert_eq "$first" "$(installed_files)"

# A step that fails: the administrator is told, no temporary file stays, and the old rule still works
printf '#!/bin/sh\nexit 1\n' >/usr/local/sbin/visudo
chmod +x /usr/local/sbin/visudo
assert_eq 1 "$(status_of install_with "$OK")"
assert_says "stopped halfway"
rm /usr/local/sbin/visudo
assert_eq "$first" "$(installed_files)"

# The exit code of a tool that fails is never mistaken for ours
userdel sidus
printf '#!/bin/sh\nexit 2\n' >/usr/local/sbin/useradd
chmod +x /usr/local/sbin/useradd
assert_eq 1 "$(status_of install_with "$OK")"
assert_says "stopped halfway"
rm /usr/local/sbin/useradd
assert_eq 0 "$(status_of install_with "$OK")"
assert_eq "$first" "$(installed_files)"

# Without --yes the installer waits for a "yes" typed after the summary
answer() {
  { echo "sidus1 key=$KEY role=read-only docker=none"; sleep 2; echo "$1"; } | bash "$SETUP"
}
assert_eq 1 "$(status_of answer no)"
assert_says "Nothing was changed"
assert_eq "$first" "$(installed_files)"
assert_eq 0 "$(status_of answer yes)"
assert_eq "ROLE=read-only" "$(grep ROLE /etc/sidus/config)"
