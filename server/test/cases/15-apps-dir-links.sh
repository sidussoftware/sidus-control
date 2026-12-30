#!/bin/bash
# A user who controls a part of the path to the apps folder must not make root create folders elsewhere.
source /server/test/lib.sh
useradd --create-home deploy
as_deploy() { runuser -u deploy -- "$@"; }
as_deploy mkdir /home/deploy/data

rootless() { echo "sidus1 key=$KEY role=apps docker=rootless docker-user=deploy apps-dir=$1"; }
rootful() { echo "sidus1 key=$KEY role=apps docker=root apps-dir=$1"; }

# install_and_swap <line> <system folder>: while the installer waits for "yes", deploy turns their data folder into a link
install_and_swap() {
  {
    echo "$1"
    sleep 2
    as_deploy rm -rf /home/deploy/data
    as_deploy ln -s "$2" /home/deploy/data
    echo yes
  } | bash "$SETUP"
  local code=$?
  as_deploy rm /home/deploy/data
  as_deploy mkdir /home/deploy/data
  return $code
}

# refused_after_swap <line> <system folder> <folder that must not appear>
refused_after_swap() {
  assert_eq 1 "$(status_of install_and_swap "$1" "$2")"
  assert_says "Nothing was changed"
  assert_fails test -e "$3"
  assert_untouched
}

# Through a link made by root into deploy's home, and directly in deploy's home
ln -s /home/deploy/data /srv/data
refused_after_swap "$(rootless /srv/data/sidus-test.service.d)" /etc/systemd/system /etc/systemd/system/sidus-test.service.d
refused_after_swap "$(rootless /home/deploy/data/sidus-test)" /etc /etc/sidus-test
refused_after_swap "$(rootful /srv/data/nologin)" /etc /etc/nologin
refused_after_swap "$(rootful /home/deploy/data/nologin)" /etc /etc/nologin
# The folder that is there after the swap is a system folder
refused_after_swap "$(rootless /home/deploy/data/systemd)" /etc /etc/systemd/sidus-test
# What deploy writes in the link does not reach the administrator's terminal
refused_after_swap "$(rootless /home/deploy/data/x)" $'/etc/\e[2J' /etc/x
assert_fails grep -q $'\e' "$OUTPUT"
# Not a system folder, but deploy could not write there either
refused_after_swap "$(rootless /srv/data/sidus-test)" /opt /opt/sidus-test

# A link of deploy in the middle, which is neither in the written path nor in the final one
as_deploy ln -s /opt /home/deploy/hop
ln -s /home/deploy/hop /srv/chain
# A folder where everybody can write
install -d -m 1777 /srv/shared
for path in /srv/chain/apps /srv/shared/apps /home/deploy/data/apps; do
  assert_eq 1 "$(status_of install_with "$(rootful "$path")")"
  assert_says "Create $path yourself"
  assert_fails test -e "$path"
  assert_untouched
done
assert_eq 1 "$(status_of install_with "$(rootless /srv/chain/apps)")"
assert_fails test -e /opt/apps
assert_untouched

# A link of root to a folder that does not exist yet, and from there back into deploy's home
ln -s /opt/missing/../../home/deploy/later /srv/dangling
for line in "$(rootless /srv/dangling/apps)" "$(rootful /srv/dangling/apps)"; do
  assert_eq 1 "$(status_of install_with "$line")"
  assert_says "Create /srv/dangling/apps yourself"
  assert_fails test -e /home/deploy/later
  assert_untouched
done
# The same, but the link appears while the installer waits for "yes"
make_link_late() {
  { rootful /srv/late/apps; sleep 2; ln -s /opt/missing/../../home/deploy/later /srv/late; echo yes; } | bash "$SETUP"
}
assert_eq 1 "$(status_of make_link_late)"
assert_says "Create /srv/late/apps yourself"
assert_fails test -e /home/deploy/later
assert_untouched

# Without a swap: deploy creates it below their own folder, root creates it where only root can write
assert_eq 0 "$(status_of install_with "$(rootless /srv/data/apps)")"
assert_eq "deploy:deploy" "$(stat -c %U:%G /home/deploy/data/apps)"
ln -s /opt /srv/disk
assert_eq 0 "$(status_of install_with "$(rootless /srv/disk/more/apps)")"
assert_eq "root:root" "$(stat -c %U:%G /opt/more)"
assert_eq "deploy:deploy" "$(stat -c %U:%G /opt/more/apps)"
# Once the administrator has created the folder, the installer goes on
mkdir /home/deploy/data/rootful
assert_eq 0 "$(status_of install_with "$(rootful /home/deploy/data/rootful)")"
