#!/bin/bash
# The whole product, as its owner uses it: the panel of install/, a server with the real installer, and a browser.
# The image comes from this checkout, not from the registry. From the root of the repository:
#   docker build -f backend/Dockerfile -t ghcr.io/sidussoftware/sidus-control:test . && e2e/run.sh
# If it fails, or is stopped, e2e/results has the page and the logs, without secrets.
set -euo pipefail
cd "$(dirname "$0")"

export COMPOSE_PROJECT_NAME=sidus-e2e # never the containers and volumes of a real installation
export COMPOSE_FILE=../install/compose.yaml:compose.yaml
export SIDUS_VERSION=test BIND_ADDRESS=127.0.0.1 PORT=18080 PANEL_ADDRESSES=''
export APP_URL=http://localhost:$PORT # browsers accept the cookies of https from localhost too
APP_ENCRYPTION_KEY=$(openssl rand -hex 32)
POSTGRES_PASSWORD=$(openssl rand -hex 32)
export APP_ENCRYPTION_KEY POSTGRES_PASSWORD

save_logs() {
  mkdir -p results
  docker compose logs --no-color app | sed 's/\(setup code: \).*/\1(hidden)/' >results/app.log
  docker compose exec -T server journalctl -t sshd -n 50 --no-pager >results/sshd.log
  docker compose ps -a >results/containers.log
  tail -n 40 results/*.log
}

on_exit() {
  local code=$?
  if ((code != 0)); then save_logs || true; fi
  docker compose down -v -t 5
  exit "$code"
}
trap on_exit EXIT
trap 'exit 130' INT TERM # or on_exit would see the success of the last finished command

docker compose down -v -t 5 # what a run that was killed has left
rm -rf results
npm ci --no-audit --no-fund
npx playwright install --only-shell chromium

docker compose up -d --build --wait
docker compose exec -T server ln -s /docker/docker.sock /run/docker.sock
docker pull -q alpine:3.22
docker save alpine:3.22 | docker compose exec -T docker docker load
for service in web db; do
  docker compose exec -T docker docker run -d --name "shop-$service-1" --restart unless-stopped \
    --label com.docker.compose.project=shop --label "com.docker.compose.service=$service" alpine:3.22 sleep infinity
done

SETUP_CODE=$(docker compose logs app | sed -n 's/.*setup code: \([0-9a-f]\{32\}\)$/\1/p')
export SETUP_CODE
# A field that cannot be filled in is reported with its value, which can be the password or the setup code
npx playwright test --reporter=list 2>&1 | sed -uE 's/fill\(".*"\)/fill(hidden)/; s/value="[^"]*"/value=hidden/'
echo "PASS end to end"
