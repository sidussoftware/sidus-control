#!/bin/bash
# Docker knows the passwords of the containers: nothing of that reaches the panel. And the panel can run nothing else.
source /server/test/lib.sh

assert_eq 0 "$(status_of install_with "$OK")"

for mode in '' gone hang-stats broken garbage bad-id; do
  fake_docker $mode
  out=$(status 2>&1) # errors included
  assert_valid "$out"
  if grep -q TOPSECRET <<<"$out"; then fail "$mode: a secret in the output: $out"; fi
done
assert_nothing_left
assert_eq "" "$(grep -rl TOPSECRET /tmp /var/log /run/log 2>/dev/null)"

# sudo: one command, without arguments
rules=$(sudo -n -l -U sidus | sed -n '/may run the following/,$p' | tail -n +2)
# Some versions of sudo write "" as \"\"
assert_eq '    (root) NOPASSWD: /usr/local/bin/sidus-containers ""' "${rules//\\/}"
assert_eq 1 "$(status_of runuser -u sidus -- sudo -n /usr/local/bin/sidus-containers x)"
assert_says "password is required"
