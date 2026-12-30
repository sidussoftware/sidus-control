#!/bin/bash
# Installs the panel in an empty folder with the commands written in the guides, and checks what its owner relies on.
# The image comes from this checkout, not from the registry:
#   docker build -f backend/Dockerfile -t ghcr.io/sidussoftware/sidus-control:test . && install/test.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
folder=$(mktemp -d)
export COMPOSE_PROJECT_NAME=sidus-install-test # never the containers and volumes of a real installation
proxy=sidus-install-test-proxy # a network of its own, and a database on it
output='' # of the last command that had to fail

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

on_exit() {
  local code=$?
  if ((code != 0)); then
    printf '%s\n' "$output"
    docker compose -p "$COMPOSE_PROJECT_NAME" logs --tail 40 || true
  fi
  cd / # without the .env, which can be incomplete
  docker compose -p "$COMPOSE_PROJECT_NAME" down -v >/dev/null 2>&1 || true
  docker rm -fv "$proxy-db" >/dev/null 2>&1 || true
  docker network rm "$proxy" >/dev/null 2>&1 || true
  rm -rf "$folder"
}
trap on_exit EXIT

# assert_eq <expected> <actual>
assert_eq() { [[ $1 == "$2" ]] || fail "expected '$1', got '$2'"; }

# guide_block <file in docs/> <name>: the code block that follows <!-- test: name -->
guide_block() {
  local block
  block=$(awk -v mark="<!-- test: $2 -->" '
    $0 == mark { found = 1; next }
    found && /^```$/ { exit }
    found && !/^```/' "$root/docs/$1")
  [[ -n $block ]] || fail "docs/$1 has no block named $2"
  printf '%s\n' "$block"
}

# run_guide <file in docs/> <name>: as pasted into a terminal. A command that fails does not stop the next ones, and
# a command that reads its input takes the lines that follow it.
run_guide() {
  local commands
  commands=$(guide_block "$@")
  bash <<<"$commands"
}

# set_env <variable> <value>
set_env() { sed -i "s|^$1=.*|$1=$2|" .env; }

# must_not_start <text…>: "up" fails and somewhere says each text
must_not_start() {
  local text
  if output=$(docker compose up -d --wait 2>&1); then fail "it started without: $1"; fi
  output+=$(docker compose logs --tail 20 app 2>&1 || true)
  for text in "$@"; do [[ $output == *"$text"* ]] || fail "it did not start, but nothing says: $text"; done
}

sql() { docker compose exec -T db psql -qAt -U sidus -v ON_ERROR_STOP=1 -c "$1"; }
ssh_key() { docker compose exec -T app ssh-keygen -y -f /data/ssh/id_ed25519; }
# The code of this start only
setup_code() { docker compose logs app --since "$(docker inspect -f '{{.State.StartedAt}}' "$(docker compose ps -q app)")" |
  grep -c 'setup code' || true; }

# A release has guides and settings of the same version; between two releases they show the last one
version=$(grep -A1 '<artifactId>sidus-control</artifactId>' "$root/backend/pom.xml" | sed -n 's|.*<version>\(.*\)</version>.*|\1|p')
[[ -n $version ]] || fail "no version in backend/pom.xml"
if [[ $version != *-SNAPSHOT ]]; then
  while read -r shown; do assert_eq "$version" "$shown"; done < <(
    sed -n 's/^\(SIDUS_\)\?VERSION=//p' "$root/install/.env.example" "$root"/docs/*.md)
fi

cd "$folder"
cp "$root/install/compose.yaml" "$root/install/.env.example" .
mv .env.example .env

echo "== The settings to fill in are really asked for"
for name in APP_URL APP_ENCRYPTION_KEY POSTGRES_PASSWORD; do
  sed "s/^\(APP_URL\|APP_ENCRYPTION_KEY\|POSTGRES_PASSWORD\)=.*/\1=x/; s/^$name=.*/$name=/" "$root/install/.env.example" >.env
  must_not_start "$name" ".env"
done
assert_eq "" "$(docker ps -aq --filter "label=com.docker.compose.project=$COMPOSE_PROJECT_NAME")"

echo "== Installation with the commands of the guide"
cp "$root/install/.env.example" .env
run_guide install.md settings
[[ $(grep -cE '^(APP_ENCRYPTION_KEY|POSTGRES_PASSWORD)=[0-9a-f]{64}$' .env) == 2 ]] || fail "the secrets are not in .env"
assert_eq 600 "$(stat -c %a .env)"
before=$(<.env)
run_guide install.md settings
assert_eq "$before" "$(<.env)" # a second run must not replace the key of the stored secrets
set_env SIDUS_VERSION test
set_env APP_URL https://panel.example.com

encryption_key=$(sed -n 's/^APP_ENCRYPTION_KEY=//p' .env)
set_env APP_ENCRYPTION_KEY wrong-key
must_not_start "APP_ENCRYPTION_KEY must be 64 hex digits"
[[ $output != *wrong-key* ]] || fail "the log shows the key"
set_env APP_ENCRYPTION_KEY "$encryption_key"
set_env APP_URL panel.example.com
must_not_start 'APP_URL: "panel.example.com" is not an address like https://'
set_env APP_URL https://panel.example.com

run_guide install.md start
[[ $(run_guide install.md setup-code) =~ Open\ https://panel.example.com\ and\ enter\ this\ setup\ code:\ [0-9a-f]{32}$ ]] ||
  fail "no setup code in the log"
assert_eq '{"status":"UP"}' "$(curl -fsS http://127.0.0.1:8080/actuator/health | jq -c '{status}')"

echo "== What runs"
# Name, limit of memory, published addresses
assert_eq "app 805306368 127.0.0.1:8080 | db 268435456 " "$(for service in app db; do
  docker inspect -f "$service"' {{.HostConfig.Memory}} {{range .NetworkSettings.Ports}}{{range .}}{{.HostIp}}:{{.HostPort}}{{end}}{{end}}' \
    "$(docker compose ps -q $service)"
done | paste -sd '|' | sed 's/|/ | /')"
assert_eq 10001 "$(docker compose exec -T app id -u)"

echo "== On the network of a proxy whose own database is called db too"
docker network create "$proxy" >/dev/null
docker run -d --name "$proxy-db" --network "$proxy" --network-alias db -e POSTGRES_PASSWORD=other postgres:17 >/dev/null
guide_block install.md override | sed "s/npm_default/$proxy/" >compose.override.yaml
docker compose up -d --wait
db_host=$(docker compose exec -T app sh -c 'echo "$DATABASE_URL"' | sed 's|.*//\(.*\):.*|\1|')
assert_eq 1 "$(docker compose exec -T app getent ahostsv4 "$db_host" | awk '{print $1}' | sort -u | wc -l)"

echo "== Data and SSH key survive down and up"
sql "INSERT INTO accounts (id, username, password_hash, totp_secret, last_totp_step, language)
  VALUES (gen_random_uuid(), 'test', 'x', 'x', 0, 'en');
  INSERT INTO activities (id, type, detail) VALUES (gen_random_uuid(), 'SERVER_ADDED', 'kept');
  INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time)
  VALUES ('a', 'a', 0, 0, 1, 9999999999999)"
key=$(ssh_key)
[[ $key == "ssh-ed25519 "* ]] || fail "no SSH key"
docker compose down
docker compose up -d --wait
assert_eq kept "$(sql 'SELECT detail FROM activities')"
assert_eq "$key" "$(ssh_key)"
assert_eq 0 "$(setup_code)"

echo "== Backup, and restore on an empty server"
run_guide backup-restore.md backup
export backup
backup=$(ls backups/*.dump)
good=$(sha256sum "$backup")
docker compose stop db
if output=$(run_guide backup-restore.md backup 2>&1); then fail "a backup without the database looks good"; fi
assert_eq "$good" "$(sha256sum "$backup")"
docker compose down -v
run_guide backup-restore.md restore
assert_eq "kept test 0" "$(sql "SELECT detail || ' ' || username || ' ' || (SELECT count(*) FROM spring_session) FROM activities, accounts")"
[[ $(ssh_key) != "$key" ]] || fail "the SSH key is in the backup"

echo "== A restore replaces what is there"
sql "INSERT INTO activities (id, type) VALUES (gen_random_uuid(), 'LOGIN_FAILED')"
good=$backup
size=$(stat -c %s "$good")
: >empty.dump
head -c $((size / 2)) "$good" >half.dump
head -c $((size * 9 / 10)) "$good" >almost.dump
# Whole, but not of this panel: a database without tables, and one of another program that uses Flyway too
docker compose exec -T db createdb -U sidus other
docker compose exec -T db pg_dump -U sidus -Fc other >no-tables.dump
docker compose exec -T db psql -q -U sidus -d other -c "CREATE TABLE flyway_schema_history AS SELECT 'V1__create_accounts.sql' AS script"
docker compose exec -T db pg_dump -U sidus -Fc other >other-program.dump
docker compose exec -T db dropdb -U sidus other
for backup in '' missing.dump empty.dump half.dump almost.dump no-tables.dump other-program.dump; do
  if output=$(run_guide backup-restore.md restore 2>&1); then fail "it restored '$backup'"; fi
  assert_eq 2 "$(sql 'SELECT count(*) FROM activities')"
  curl -fsS -o /dev/null http://127.0.0.1:8080/actuator/health || fail "'$backup' stopped the panel"
  [[ $backup != *-* || $output == *"not a backup of Sidus Control"* ]] || fail "nothing says what is wrong with '$backup'"
done
backup=$good
run_guide backup-restore.md restore
assert_eq kept "$(sql 'SELECT detail FROM activities')"

echo "== Lost .env"
key=$(ssh_key)
cp "$root/install/.env.example" .env
run_guide install.md settings
set_env SIDUS_VERSION test
set_env APP_URL https://panel.example.com
docker compose stop
run_guide backup-restore.md lost-env-database
run_guide backup-restore.md backup
run_guide backup-restore.md lost-env-password
assert_eq kept "$(sql 'SELECT detail FROM activities')"
assert_eq "$key" "$(ssh_key)"

echo "== Lost password or phone"
sql "INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time)
  VALUES ('a', 'a', 0, 0, 1, 9999999999999)"
run_guide install.md reset-account
assert_eq "0 0 1" "$(sql "SELECT (SELECT count(*) FROM accounts) || ' ' || (SELECT count(*) FROM spring_session) || ' '
  || (SELECT count(*) FROM activities WHERE detail = 'kept')")"
assert_eq 1 "$(setup_code)"

echo "PASS installation"
