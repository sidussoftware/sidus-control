#!/bin/bash
# --remove takes away what the installer created, and nothing else.
source /server/test/lib.sh

users_before=$(cat /etc/passwd /etc/group)
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
assert_says "not installed"

assert_eq 0 "$(status_of install_with "$OK")"
echo data >/srv/apps/file
runuser -u sidus -- sleep 300 & # like a panel connected at this moment
sleep 1
assert_eq 0 "$(status_of /usr/local/sbin/sidus-setup --remove)"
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

# It can be installed again
assert_eq 0 "$(status_of install_with "$OK")"
