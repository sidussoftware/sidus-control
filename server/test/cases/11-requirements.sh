#!/bin/bash
# When something is missing, the installer says what, and changes nothing.
source /server/test/lib.sh

refused() {
  assert_eq 1 "$(status_of install_with "$OK")"
  assert_says "$1"
  assert_untouched
}

# A missing program
jq=$(command -v jq)
mv "$jq" "$jq.hidden"
refused jq
mv "$jq.hidden" "$jq"

# An old OpenSSH
printf '#!/bin/sh\necho OpenSSH_8.1p1 >&2\n' >/usr/local/sbin/sshd
chmod +x /usr/local/sbin/sshd
refused "OpenSSH 8.2"
rm /usr/local/sbin/sshd

# No ed25519 host key: sshd would use the default one, or the administrator chose others
mv /etc/ssh/ssh_host_ed25519_key /tmp/
refused "ed25519"
assert_says "ssh-keygen -A"
assert_fails grep -q "HostKey" "$OUTPUT"
mv /tmp/ssh_host_ed25519_key /etc/ssh/
echo "HostKey /etc/ssh/ssh_host_rsa_key" >/etc/ssh/sshd_config.d/10-admin.conf
refused "ed25519"
assert_says "HostKey /etc/ssh/ssh_host_ed25519_key"

# An SSH configuration that is already broken
echo "NoSuchOption yes" >/etc/ssh/sshd_config.d/10-admin.conf
refused "NoSuchOption"
assert_says "already has an error"
rm /etc/ssh/sshd_config.d/10-admin.conf

# Not root
assert_eq 1 "$(status_of runuser -u nobody -- bash "$SETUP" --yes)"
assert_says root

# Piped into bash: the script could not copy itself
assert_eq 1 "$(bash -s -- --yes <"$SETUP" >"$OUTPUT" 2>&1; echo $?)"
assert_says "Download"

# An option that does not exist
assert_eq 1 "$(status_of bash "$SETUP" --force)"
assert_says Usage
assert_untouched

# Somebody else's sidus group, then user: neither installing nor removing touches them
groupadd sidus
assert_eq 1 "$(status_of install_with "$OK")"
assert_says group
groupdel sidus
useradd --create-home sidus
mkdir /etc/sidus
echo "sidus ALL=(root) NOPASSWD: /usr/bin/true" >/etc/sudoers.d/sidus
theirs() { getent passwd sidus; ls -lA /home/sidus /etc/sidus; cat /etc/sudoers.d/sidus; }
before=$(theirs)
assert_eq 1 "$(status_of install_with "$OK")"
assert_says "already has a user named sidus"
assert_eq 1 "$(status_of bash "$SETUP" --remove)"
assert_says "already has a user named sidus"
assert_eq "$before" "$(theirs)"
userdel -r sidus 2>/dev/null
rm -r /etc/sidus /etc/sudoers.d/sidus
assert_untouched

# Files that somebody else created with our names
for path in /etc/ssh/sshd_config.d/20-sidus.conf /etc/sudoers.d/sidus /usr/local/bin/sidus-gate /etc/sidus/notes; do
  if [[ $path == /etc/sidus/* ]]; then mkdir /etc/sidus; fi
  echo "# somebody else's" >"$path"
  assert_eq 1 "$(status_of install_with "$OK")"
  assert_says "was not created by Sidus Control"
  assert_eq 0 "$(status_of bash "$SETUP" --remove)"
  assert_says "not installed"
  assert_eq "# somebody else's" "$(cat "$path")"
  rm "$path"
  if [[ $path == /etc/sidus/* ]]; then rmdir /etc/sidus; fi
  assert_untouched
done

# sshd runs /etc/ssh/sshrc with /bin/sh before our gate: bash would do what the panel puts in some variables
echo ":" >/etc/ssh/sshrc
sh=$(readlink /bin/sh)
ln -sf bash /bin/sh
refused "/etc/ssh/sshrc"
ln -sf "$sh" /bin/sh # accepted again: the installation below works with sshrc in place

# No number left for the user
cp /etc/passwd /tmp/passwd
for number in {600..699}; do echo "taken$number:x:$number:65534::/nonexistent:/bin/false"; done >>/etc/passwd
assert_eq 1 "$(status_of install_with "$OK")"
assert_says "between 600 and 699"
assert_fails getent passwd sidus
cp /tmp/passwd /etc/passwd
assert_eq 0 "$(status_of bash "$SETUP" --remove)"
rm -r /srv/apps
assert_untouched

# A Docker that is not running is only a warning
assert_eq 0 "$(status_of install_with "$OK")"
assert_says "Warning"
