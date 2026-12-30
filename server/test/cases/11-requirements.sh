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

# No ed25519 host key
mv /etc/ssh/ssh_host_ed25519_key.pub /tmp/
refused ed25519
mv /tmp/ssh_host_ed25519_key.pub /etc/ssh/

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

# A Docker that is not running is only a warning
assert_eq 0 "$(status_of install_with "$OK")"
assert_says "Warning"
