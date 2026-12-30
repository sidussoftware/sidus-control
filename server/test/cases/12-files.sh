#!/bin/bash
# What the installer puts on the server, and what the panel's key and the sidus user can do with it.
source /server/test/lib.sh
useradd --create-home deploy

owner_and_mode() { stat -c '%U:%G %a' "$1"; }
as_sidus() { runuser -u sidus -- "$@"; }
NO_DOCKER='{"containers":[],"containersError":"DOCKER_UNREACHABLE"}'

assert_eq 0 "$(status_of install_with "$OK")"
assert_eq "Host fingerprint: $(ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub | cut -d' ' -f2)" "$(tail -n1 "$OUTPUT")"

# Everything belongs to root, and only root can change it
for path in /usr/local/bin/sidus-gate /usr/local/bin/sidus-containers /usr/local/sbin/sidus-setup /etc/sidus /etc/sidus/.ssh; do
  assert_eq "root:root 755" "$(owner_and_mode "$path")"
done
assert_eq "root:root 440" "$(owner_and_mode /etc/sudoers.d/sidus)"
assert_eq "root:root 644" "$(owner_and_mode /etc/sidus/config)"
assert_eq "root:root 644" "$(owner_and_mode /etc/ssh/sshd_config.d/20-sidus.conf)"
assert_eq "root:root 644" "$(owner_and_mode ~sidus/.ssh/authorized_keys)"
assert_eq "" "$(find / -xdev \( -user sidus -o -group sidus \) -not -path '/proc/*')"
assert_eq "" "$(find /etc /usr/local -name '.sidus.*')"
cmp "$SETUP" /usr/local/sbin/sidus-setup || fail "the copy of the installer is different"

assert_eq "SCRIPT_VERSION=1
ROLE=apps
DOCKER=root
DOCKER_USER=
APPS_DIR=/srv/apps" "$(cat /etc/sidus/config)"
assert_eq "root:root 755" "$(owner_and_mode /srv/apps)"

# The user: own group only, no password, no shell but the gate
assert_eq "sidus" "$(id -Gn sidus)"
assert_eq "L" "$(passwd -S sidus | cut -d' ' -f2)"
assert_eq "/usr/local/bin/sidus-gate" "$(getent passwd sidus | cut -d: -f7)"

# Its numbers are far from those that users inside containers have, like 999; one that is there keeps its own
for number in "$(id -u sidus)" "$(id -g sidus)"; do
  ((number >= 600 && number <= 699)) || fail "sidus has the number $number"
done
usermod --uid 555 sidus
assert_eq 0 "$(status_of install_with "$OK")"
assert_eq 555 "$(id -u sidus)"

# The gate: exactly "status" and nothing else
assert_valid "$(status)"
for command in "" "status " " status" "STATUS" "status; id" "status \$(id)" "bash" $'status\nid'; do
  assert_eq 64 "$(SSH_ORIGINAL_COMMAND=$command status_of as_sidus /usr/local/bin/sidus-gate)"
done
assert_eq 64 "$(status_of as_sidus env -u SSH_ORIGINAL_COMMAND /usr/local/bin/sidus-gate)"

# sudo: only sidus-containers, without arguments, as root
assert_eq "$NO_DOCKER" "$(as_sidus sudo -n /usr/local/bin/sidus-containers)"
assert_eq 1 "$(status_of as_sidus sudo -n /usr/local/bin/sidus-containers x)" # 1 is sudo; the script itself says 64
assert_fails as_sidus sudo -n -u deploy /usr/local/bin/sidus-containers
assert_fails as_sidus sudo -n id
assert_eq 64 "$(status_of /usr/local/bin/sidus-containers x)"

# The key, and that sshd accepts the file (StrictModes)
assert_eq "restrict,command=\"/usr/local/bin/sidus-gate\" ssh-ed25519 $KEY sidus-control" "$(cat ~sidus/.ssh/authorized_keys)"
[[ $(status_of ssh_as_panel status) != 255 ]] || fail "sshd refused the panel's key"

# Rootless Docker: the folder belongs to its user, and sudo runs only as that user
assert_eq 0 "$(status_of install_with "sidus1 key=$KEY role=apps docker=rootless docker-user=deploy apps-dir=/srv/more/apps")"
assert_eq "root:root 755" "$(owner_and_mode /srv/more)"
assert_eq "deploy:deploy 755" "$(owner_and_mode /srv/more/apps)"
assert_eq "$NO_DOCKER" "$(as_sidus sudo -n -u deploy /usr/local/bin/sidus-containers)"
assert_fails as_sidus sudo -n /usr/local/bin/sidus-containers
assert_eq 0 "$(status_of install_with "sidus1 key=$KEY role=apps docker=rootless docker-user=deploy apps-dir=/home/deploy/new/apps/")"
assert_eq "deploy:deploy 755" "$(owner_and_mode /home/deploy/new)"
assert_eq "APPS_DIR=/home/deploy/new/apps" "$(grep APPS_DIR /etc/sidus/config)"

# from=: accepted from the right address, refused from any other
READ_ONLY="sidus1 key=$KEY role=read-only docker=none"
assert_eq 0 "$(status_of install_with "$READ_ONLY from=192.0.2.1,127.0.0.0/8")"
assert_eq "restrict,command=\"/usr/local/bin/sidus-gate\",from=\"192.0.2.1,127.0.0.0/8\" ssh-ed25519 $KEY sidus-control" "$(cat ~sidus/.ssh/authorized_keys)"
[[ $(status_of ssh_as_panel status) != 255 ]] || fail "sshd refused the panel's key"
assert_eq 0 "$(status_of install_with "$READ_ONLY from=192.0.2.1")"
assert_eq 255 "$(status_of ssh_as_panel status)"
