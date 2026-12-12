#!/usr/bin/env bash
# Run on a disposable CI host with ports 80 and 443 available.
set -euo pipefail
root=$PWD
cd "$(mktemp -d)"
cp "$root/compose.yaml" .
export ID_DOMAIN=localhost
export COMPOSE_PROJECT_NAME=lin-id-test
trap 'docker rm -f lin-id-test-db >/dev/null 2>&1 || true; docker compose down -v' EXIT
mkdir tls
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost \
  -addext subjectAltName=DNS:localhost -keyout tls/privkey.pem -out tls/fullchain.pem
node "$root/scripts/signing-keys.js" init signing.jwk
sudo chown 10001:10001 signing.jwk
cat > server.env <<EOF
DB_URL=jdbc:postgresql://db:5432/linyan
DB_USERNAME=linyan
DB_PASSWORD=ci-only
ID_SETTINGS_KEY=$(openssl rand -base64 32)
SMTP_HOST=localhost
SMTP_USERNAME=test
SMTP_PASSWORD=test
SMTP_FROM=test@example.test
MANAGEMENT_HEALTH_MAIL_ENABLED=false
EOF
docker compose create --pull never
docker run -d --name lin-id-test-db --network lin-id-test_default --network-alias db \
  -e POSTGRES_USER=linyan -e POSTGRES_PASSWORD=ci-only postgres:17
for i in {1..30}; do
  if docker exec lin-id-test-db pg_isready -h 127.0.0.1 -U linyan; then break; fi
  sleep 1
done
docker compose start
get() { curl -fsS --max-time 5 --cacert tls/fullchain.pem "https://localhost$1"; }
for i in {1..60}; do
  if get /actuator/health 2>/dev/null | jq -e '.status == "UP"' >/dev/null; then break; fi
  sleep 2
done
get /actuator/health | jq -e '.status == "UP"'
get /.well-known/openid-configuration | jq -e '.issuer == "https://localhost"'
get /login | grep 'id="app"'
get /status | grep 'id="app"'
get /api/v1/status | jq -e '.range == "24h" and (.components | length) == 5'
get /api/v1/announcements | jq -e 'type == "array"'
