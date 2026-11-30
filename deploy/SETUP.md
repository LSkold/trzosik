# One-time setup

Everything after this goes through pull requests from the phone (CLAUDE.md §10).
All steps except the Tailscale policy editor work fine in a phone browser.

## 1. Apps

- On Łukasz's iPhone: **GitHub** (review and merge PRs), **Claude**, **Tailscale**.
- On the wife's iPhone: **Tailscale**.
- On the iPad: **Tailscale**, signed in with Łukasz's login (for now; see the note in `deploy/tailscale-acl.hujson`).

## 2. Tailscale (PC is more comfortable)

1. Create the tailnet. In **DNS**, enable MagicDNS and HTTPS Certificates.
2. Invite the wife's login.
3. **Access controls:** paste `deploy/tailscale-acl.hujson`, replace the example emails, save.
4. **Settings → Keys:** create a one-off, pre-approved **auth key** with tag `tag:server`. It is used once in step 3.
5. **Settings → OAuth clients:** create a client with scope `auth_keys` (write) and tag `tag:ci`. Keep the client ID and secret for step 4.

## 3. Hetzner Cloud (phone is fine)

1. Create an account and a project.
2. **Firewalls:** create a firewall with **no inbound rules**.
3. **Servers → Add server:**
   - Location in the EU (Falkenstein, Nuremberg or Helsinki).
   - Image: Ubuntu 24.04.
   - Type: shared vCPU, x86, 2 vCPU / 4 GB (CX23 at the time of writing).
   - Networking: public IPv4 + IPv6 (needed for outbound traffic only).
   - SSH keys: none.
   - Firewall: the one from step 2.
   - **Cloud config:** paste `deploy/cloud-init.yaml` with `TS_AUTHKEY_HERE` replaced by the key from 2.4.
4. After 3–5 minutes the server `srv` appears in the Tailscale admin console as `tag:server`.

## 4. GitHub (phone is fine)

Repo **Settings → Secrets and variables → Actions**, add:

- `TS_OAUTH_CLIENT_ID`
- `TS_OAUTH_SECRET`
- `TS_TRZOSIK_AUTHKEY`: in Tailscale **Settings → Keys**, create a one-off, pre-approved auth key with tag `tag:trzosik`. It is used once, when the app's sidecar first joins the tailnet as `trzosik`.

- `TRZOSIK_KEK`: the key-encryption key (CLAUDE.md §8), see "Klucz szyfrujący" below.

No registry token is needed: the deploy job logs the server into GHCR with its own short-lived `GITHUB_TOKEN`.

### Klucz szyfrujący (`TRZOSIK_KEK`)

32 random bytes from the operating system's random generator, written as base64 (44 characters ending in `=`). Never use a website generator, and never type the key by hand.

1. Open a terminal on the server. On the iPhone: Termius (Tailscale VPN on, host `100.83.145.68`, user `deploy`, no password or key; Tailscale SSH may first show a link to confirm your login). The Tailscale app itself has no terminal. On a PC: `ssh deploy@srv`.
2. Run:
   ```sh
   openssl rand -base64 32
   ```
   It prints the key once and saves it nowhere. The shell history only keeps the command, not the key.
3. Copy it into the **password manager first**, as a new item "Trzosik KEK". Without this copy, backups cannot be decrypted.
4. Paste it into GitHub as the secret `TRZOSIK_KEK`.
5. Close the terminal, then copy something else so the key is no longer on the clipboard.

The first deploy writes it to `/srv/apps/trzosik/.env` (root/deploy only). After that the deploy refuses to switch to a different key, because data encrypted with the old key would become unreadable. To rotate it later, ask for a migration PR first.

## 5. Prepare the server (once, if cloud-init did not run)

If the server was created without the cloud-init (or `tailscale up` was run by hand), Docker and the `deploy` user may be missing. The first deploy then stops with a clear error. Fix it once, as root on the server (Tailscale SSH from Termius, or the Hetzner web console):

```sh
curl -fsSL https://raw.githubusercontent.com/LSkold/trzosik/main/deploy/bootstrap.sh | sudo bash
```

It is safe to run again. It installs Docker, creates `deploy` and `/srv/apps/trzosik`, adds 2 GB swap and turns OpenSSH off. Then re-run **Actions → Deploy → Run workflow**.

## 6. Later (before real data)

- **Backups:** an account with a provider other than Hetzner (e.g. Backblaze B2, EU region) and a key limited to one bucket.
