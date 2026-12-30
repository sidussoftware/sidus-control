#!/bin/bash
# The configuration line is untrusted: it is either accepted as a whole, or refused naming the wrong field.
source /server/test/lib.sh
useradd --create-home deploy

READ_ONLY="sidus1 key=$KEY role=read-only docker=none"
ROOTLESS="sidus1 key=$KEY role=read-only docker=rootless"

# refused_line <reason> <line>
refused_line() {
  assert_eq 2 "$(status_of install_with "$2")"
  assert_says "not valid: $1"
  assert_untouched
}
# refused <field> <line>
refused() { refused_line "$1 " "$2"; }
apps_dir_refused() {
  refused apps-dir "sidus1 key=$KEY role=apps docker=root apps-dir=$1"
}

# The line as a whole
refused_line "it is empty" ""
refused_line "it must start with sidus1" "sidus2 ${OK#sidus1 }"
refused_line "it must start with sidus1" "${OK#sidus1 }"
refused_line "there must be only one space" "${OK/ role/  role}"
refused_line "there is more text after it" "$OK"$'\n'"from=192.0.2.1"
refused_line "there is more text after it" "$OK"$'\n'"yes"
# Typed in a real terminal, where the rest of a paste may not end with Enter
paste_in_terminal() {
  { sleep 1; printf '%s\nyes' "$OK"; sleep 2; echo; } | script -qec "bash $SETUP" /dev/null
}
assert_eq 2 "$(status_of paste_in_terminal)"
assert_says "one line"
assert_untouched
refused_line "it is too long" "$OK from=$(printf '1%.0s' {1..4000})"

for character in $'\t' $'\r' $'\e[2J'; do
  refused_line "it contains a tab or another control character" "${OK/ role/${character}role}"
  assert_fails grep -q "$character" "$OUTPUT"
done
refused_line "it contains a tab or another control character" "$OK"$'\r'

# Unknown, repeated and missing fields
refused_line "unknown field extra" "$OK extra=1"
refused_line "unknown field" "$OK "$'\u00e8=1'
refused from "$READ_ONLY from"
refused role "$OK role=apps"
refused from "$READ_ONLY from=192.0.2.1 from=192.0.2.2"
refused key "sidus1 role=read-only docker=none"
refused role "sidus1 key=$KEY docker=none"
refused docker "sidus1 key=$KEY role=read-only"

# key
refused key "${OK/key=AAAA/key=BBBB}"
refused key "${OK/$KEY/${KEY}A}"
refused key "${OK/$KEY/${KEY%?}}"
refused key "${OK/$KEY/${KEY%?}=}"

# role and docker
refused role "${OK/role=apps/role=admin}"
refused role "${OK/role=apps/role=\$(id)}"
refused docker "${READ_ONLY/none/podman}"
refused docker "${OK/docker=root/docker=none}"

# docker-user
refused docker-user "$ROOTLESS"
refused docker-user "$READ_ONLY docker-user=deploy"
refused docker-user "$ROOTLESS docker-user=nobody-here"
refused docker-user "$ROOTLESS docker-user=root"
useradd --non-unique --uid 0 also-root 2>/dev/null
refused docker-user "$ROOTLESS docker-user=also-root"
refused docker-user "$ROOTLESS docker-user=ALL"
useradd --home-dir /etc/sidus sidus # as when the installer runs again
assert_eq 2 "$(status_of install_with "$ROOTLESS docker-user=sidus")"
assert_says "not valid: docker-user "
userdel sidus
long_name=$(printf 'a%.0s' {1..32})
echo "$long_name:x:2000:2000::/:/bin/sh" >>/etc/passwd
echo "${long_name}a:x:2001:2001::/:/bin/sh" >>/etc/passwd
refused docker-user "$ROOTLESS docker-user=${long_name}a"
refused docker-user "$ROOTLESS docker-user=deploy,root"

# apps-dir
refused apps-dir "sidus1 key=$KEY role=apps docker=root"
refused apps-dir "$READ_ONLY apps-dir=/srv/apps"
apps_dir_refused ""
apps_dir_refused srv/apps
apps_dir_refused /srv
apps_dir_refused /srv/
for folder in etc usr bin sbin lib lib64 boot dev proc sys run root tmp; do
  apps_dir_refused "/$folder/x"
done
apps_dir_refused /srv/../etc
apps_dir_refused /srv//apps
apps_dir_refused /./etc/x
apps_dir_refused "/srv/apps;id"
apps_dir_refused "/srv/\$(id)"
apps_dir_refused /var/run/x # /var/run is a link to /run
ln -s /etc /home/deploy/link
apps_dir_refused /home/deploy/link/x
assert_fails test -e /etc/x
touch /srv/file
apps_dir_refused /srv/file

# from
refused from "$READ_ONLY from="
refused from "$READ_ONLY from=*"
refused from "$READ_ONLY from=panel.example.com"
refused from "$READ_ONLY from=\"192.0.2.1\""

# Good lines: any order, spaces around the line
assert_eq 0 "$(status_of install_with "  $OK  ")"
assert_eq 0 "$(status_of install_with "sidus1 docker=none from=192.0.2.0/24,2001:db8::1 role=read-only key=$KEY")"
assert_eq 0 "$(status_of install_with "${READ_ONLY/none/root}")"
assert_eq 0 "$(status_of install_with "$ROOTLESS docker-user=deploy")"
assert_eq 0 "$(status_of install_with "$ROOTLESS docker-user=$long_name")"
