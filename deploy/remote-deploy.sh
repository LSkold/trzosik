#!/usr/bin/env bash
# Runs on the server as the "deploy" user, piped over Tailscale SSH by
# .github/workflows/deploy.yml. Expects TAG, GHCR_USER, GHCR_TOKEN and
# (first deploy only) TS_AUTHKEY to be exported before this script.
# Never prints secrets.
set -euo pipefail
APP_DIR=/srv/apps/trzosik
cd "$APP_DIR"

fail() { echo "::error::$*"; exit 1; }

# Preflight: the server must have been prepared (deploy/bootstrap.sh).
command -v docker >/dev/null || fail "Docker is missing on the server. Run deploy/bootstrap.sh once (see deploy/SETUP.md)."
docker compose version >/dev/null 2>&1 || fail "Docker Compose plugin is missing. Run deploy/bootstrap.sh once."
docker info >/dev/null 2>&1 || fail "User 'deploy' cannot use Docker. Run deploy/bootstrap.sh once."
[ -f compose.yml ] && [ -f serve.json ] || fail "compose.yml or serve.json was not copied."

# .env holds secrets and stays on the server (mode 600).
umask 077
touch .env
chmod 600 .env
set_env() {  # set_env KEY VALUE: replace or append one line
  local tmp; tmp=$(mktemp)
  grep -v "^$1=" .env > "$tmp" || true
  printf '%s=%s\n' "$1" "$2" >> "$tmp"
  mv "$tmp" .env
}
if ! grep -q '^POSTGRES_PASSWORD=' .env; then
  echo "First deploy: generating the database password."
  set_env POSTGRES_PASSWORD "$(openssl rand -hex 24)"
fi
# The key-encryption key comes from the GitHub secret TRZOSIK_KEK. It is never
# replaced silently: data encrypted with the old key would become unreadable.
[ -n "${TRZOSIK_KEK:-}" ] || fail "Secret TRZOSIK_KEK is empty. Generate it and add it in GitHub (deploy/SETUP.md, step 'Klucz szyfrujący')."
current_kek=$(grep '^TRZOSIK_KEK=' .env | cut -d= -f2- || true)
if [ -z "$current_kek" ]; then
  echo "First deploy with encryption: storing the key-encryption key."
  set_env TRZOSIK_KEK "$TRZOSIK_KEK"
elif [ "$current_kek" != "$TRZOSIK_KEK" ]; then
  fail "TRZOSIK_KEK in GitHub differs from the one on the server. Refusing to switch keys: encrypted data would become unreadable. Restore the old secret (from your password manager)."
fi
unset current_kek

# The sidecar needs an auth key only until it has joined the tailnet once;
# after that its state lives in the ts-state volume.
if ! docker volume inspect trzosik_ts-state >/dev/null 2>&1; then
  [ -n "${TS_AUTHKEY:-}" ] || fail "Secret TS_TRZOSIK_AUTHKEY is empty. Add a Tailscale auth key with tag:trzosik (deploy/SETUP.md)."
  set_env TS_AUTHKEY "$TS_AUTHKEY"
fi
set_env TAG "$TAG"

echo "Pulling images for $TAG"
echo "$GHCR_TOKEN" | docker login ghcr.io -u "$GHCR_USER" --password-stdin >/dev/null
trap 'docker logout ghcr.io >/dev/null 2>&1 || true' EXIT
docker compose pull --quiet
docker logout ghcr.io >/dev/null

echo "Starting containers"
docker compose up -d --remove-orphans --wait --wait-timeout 180

# The key was single-use; drop it from .env once the sidecar is in.
set_env TS_AUTHKEY ""

docker compose ps --format 'table {{.Service}}\t{{.Status}}'
docker image prune -f --filter "until=168h" >/dev/null
echo "Deployed $TAG"
