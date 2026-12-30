#!/bin/bash
# The configuration line is untrusted: it is either accepted as a whole, or refused naming the wrong field.
source /server/test/lib.sh
useradd --create-home deploy

READ_ONLY="sidus1 key=$KEY role=read-only docker=none"
ROOTLESS="sidus1 key=$KEY role=read-only docker=rootless"

# refused <text in the message> <line>
refused() {
  assert_eq 2 "$(status_of install_with "$2")"
  assert_says "$1"
  assert_untouched
}
apps_dir_refused() {
  refused apps-dir "sidus1 key=$KEY role=apps docker=root apps-dir=$1"
}

# The line as a whole
refused empty ""
refused sidus1 "sidus2 ${OK#sidus1 }"
refused sidus1 "${OK#sidus1 }"
refused "one space" "${OK/ role/  role}"
refused "one line" "$OK"$'\n'"from=192.0.2.1"
refused "one line" "$OK"$'\n'"yes"
# Typed in a real terminal, where the rest of a paste may not end with Enter
paste_in_terminal() {
  { sleep 1; printf '%s\nyes' "$OK"; sleep 2; echo; } | script -qec "bash $SETUP" /dev/null
}
assert_eq 2 "$(status_of paste_in_terminal)"
assert_says "one line"
assert_untouched
refused "too long" "$OK from=$(printf '1%.0s' {1..4000})"

# Unknown, repeated and missing fields
refused extra "$OK extra=1"
refused "field" "$OK "$'\e[2Jx=1'
assert_fails grep -q $'\e' "$OUTPUT"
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
refused docker-user "$ROOTLESS docker-user=deploy,root"

# apps-dir
refused apps-dir "sidus1 key=$KEY role=apps docker=root"
refused apps-dir "$READ_ONLY apps-dir=/srv/apps"
apps_dir_refused ""
apps_dir_refused srv/apps
apps_dir_refused /srv
apps_dir_refused /srv/
apps_dir_refused /etc/x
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
assert_eq 0 "$(status_of install_with "$ROOTLESS docker-user=deploy")"
