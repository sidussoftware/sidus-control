#!/bin/bash
# --remove takes away what the installer created, and nothing else.
source /server/test/lib.sh

users_before=$(cat /etc/passwd /etc/group)
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_says "not installed"

assert_eq 0 "$(status_of install_with "$OK")"
echo data >/srv/apps/file
runuser -u sidus -- sleep 300 & # like a panel connected at this moment
# A process of a container, whose user has the same number as sidus: it has another root folder
mkdir /tmp/jail
mount -t tmpfs none /tmp/jail
mkdir /tmp/jail/usr
mount --rbind /usr /tmp/jail/usr
for folder in bin lib lib64; do ln -s "usr/$folder" "/tmp/jail/$folder"; done
chroot --userspec="$(id -u sidus):$(id -g sidus)" /tmp/jail /usr/bin/sleep 300 &
contained=$!
sleep 1
assert_eq 0 "$(status_of /usr/local/sbin/sidus-setup --remove)"
kill -0 "$contained" || fail "--remove stopped a process of a container"
kill "$contained"
assert_says /srv/apps
assert_eq data "$(cat /srv/apps/file)"
rm -r /srv/apps
assert_untouched
assert_eq "$users_before" "$(cat /etc/passwd /etc/group)"

# After somebody deleted the user, or the files, by hand
assert_eq 0 "$(status_of install_with "$OK")"
userdel sidus
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
rm -r /srv/apps
assert_untouched
assert_eq 0 "$(status_of install_with "$OK")"
rm -r /etc/sidus
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
rm -r /srv/apps
assert_untouched

assert_eq 0 "$(status_of install_with "$OK")"
userdel sidus
rm -r /etc/sidus
echo "# somebody else's" >/usr/local/bin/sidus-gate
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_eq "# somebody else's" "$(cat /usr/local/bin/sidus-gate)"
rm -r /srv/apps /usr/local/bin/sidus-gate
assert_untouched

# A tool that fails: the administrator is told, and can run it again
assert_eq 0 "$(status_of install_with "$OK")"
printf '#!/bin/sh\nexit 8\n' >/usr/local/sbin/userdel
chmod +x /usr/local/sbin/userdel
assert_eq 1 "$(status_of bash "$SETUP" --remove)"
assert_says "stopped halfway"
rm /usr/local/sbin/userdel
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
rm -r /srv/apps
assert_untouched

# It can be installed again
assert_eq 0 "$(status_of install_with "$OK")"
