#!/usr/bin/env bash
# Prepares the shared server for app deploys. Safe to run more than once.
# It does what deploy/cloud-init.yaml does, minus the Tailscale login,
# plus a swap file for the small server.
#
# Run once as root on the server (Tailscale SSH or the Hetzner web console):
#   curl -fsSL https://raw.githubusercontent.com/LSkold/trzosik/main/deploy/bootstrap.sh | sudo bash
set -euo pipefail

[ "$(id -u)" -eq 0 ] || { echo "Run as root (sudo)."; exit 1; }
export DEBIAN_FRONTEND=noninteractive

step() { echo; echo "==> $*"; }

step "Packages and unattended upgrades"
apt-get update -q
apt-get install -y -q ca-certificates curl unattended-upgrades openssl
cat > /etc/apt/apt.conf.d/20auto-upgrades <<'CONF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
CONF

step "Docker Engine + Compose plugin"
if ! command -v docker >/dev/null || ! docker compose version >/dev/null 2>&1; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -q
  apt-get install -y -q docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
if [ ! -f /etc/docker/daemon.json ]; then
  mkdir -p /etc/docker
  echo '{ "log-driver": "local", "log-opts": { "max-size": "10m", "max-file": "3" } }' > /etc/docker/daemon.json
  systemctl restart docker
fi
systemctl enable --now docker

step "deploy user (used by GitHub Actions over Tailscale SSH)"
id deploy >/dev/null 2>&1 || useradd --create-home --shell /bin/bash deploy
passwd -l deploy >/dev/null
usermod -aG docker deploy

step "App folders"
install -d -o deploy -g deploy -m 0750 /srv/apps /srv/apps/trzosik

step "Swap (2 GB) for the small server"
if ! swapon --show | grep -q /swapfile; then
  [ -f /swapfile ] || { fallocate -l 2G /swapfile; chmod 600 /swapfile; mkswap /swapfile >/dev/null; }
  swapon /swapfile
  grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi
echo 'vm.swappiness=10' > /etc/sysctl.d/90-swappiness.conf
sysctl -q -p /etc/sysctl.d/90-swappiness.conf

step "Tailscale"
if command -v tailscale >/dev/null; then
  tailscale status --self --peers=false || true
  tailscale debug prefs 2>/dev/null | grep -q '"RunSSH": true' \
    || echo "WARNING: Tailscale SSH looks off. Run: tailscale set --ssh"
else
  echo "WARNING: Tailscale is not installed. See deploy/SETUP.md."
fi

step "OpenSSH off (access only via Tailscale SSH)"
systemctl disable --now ssh.socket ssh.service 2>/dev/null || true

step "Done"
docker --version
docker compose version
free -h
