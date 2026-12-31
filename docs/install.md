# Install the panel

You need a Linux machine that stays on, and about 15 minutes. You will download two files, fill in one of them, start
the panel with Docker Compose and put an HTTPS proxy in front of it.

The panel can run on one of the servers that it will watch.

- [Requirements](#requirements)
- [1. Download and fill in the settings](#1-download-and-fill-in-the-settings)
- [2. Start it](#2-start-it)
- [3. Put HTTPS in front of it](#3-put-https-in-front-of-it)
- [4. First access](#4-first-access)
- [Update](#update)
- [Change the password, or lost phone or password](#change-the-password-or-lost-phone-or-password)
- [Know when something stops](#know-when-something-stops)
- [When it does not start](#when-it-does-not-start)
- [Uninstall](#uninstall)

## Requirements

- Linux on amd64 or arm64, with about 1 GB of free memory and 3 GB of free disk.
- [Docker Engine](https://docs.docker.com/engine/install/) with Compose: `docker compose version` must answer with 2 or
  newer. A normal installation and a [rootless](https://docs.docker.com/engine/security/rootless/) one both work. If it
  is rootless, also run `sudo loginctl enable-linger $USER`: otherwise the panel stops when you log out.
- `curl` and `openssl`.
- A name for the panel, like `panel.example.com`, that points to your HTTPS proxy. If you have no proxy yet, step 3 sets
  one up. Without HTTPS the login does not work.

Run the commands of this guide as a user who can use Docker. If that is only root on your machine, become root first
with `sudo -i`.

## 1. Download and fill in the settings

Take the number of the latest version from the [releases](https://github.com/sidussoftware/sidus-control/releases),
without the `v`:

```bash
VERSION=0.1.2
mkdir -p ~/sidus-control && cd ~/sidus-control &&
  curl -fLO "https://github.com/sidussoftware/sidus-control/releases/download/v$VERSION/compose.yaml" &&
  curl -fL -o .env "https://github.com/sidussoftware/sidus-control/releases/download/v$VERSION/env.example"
```

Do not repeat the last command later: it replaces your settings.

**All the other commands in these guides run in this folder,** unless they say something else.

Now make the two secrets. These commands fill in only what is empty, so running them twice does no harm:

<!-- test: settings -->
```bash
chmod 600 .env
sed -i "s|^APP_ENCRYPTION_KEY=$|APP_ENCRYPTION_KEY=$(openssl rand -hex 32)|" .env
sed -i "s|^POSTGRES_PASSWORD=$|POSTGRES_PASSWORD=$(openssl rand -hex 32)|" .env
```

Then write the address of your panel, in place of `panel.example.com`:

```bash
sed -i 's|^APP_URL=.*|APP_URL=https://panel.example.com|' .env
```

The other settings can stay as they are. Each one is explained in the file: open `.env` with any text editor.

## 2. Start it

<!-- test: start -->
```bash
docker compose up -d --wait
```

The first time it downloads two images, then it waits until the panel answers: that takes up to two minutes on a small
machine. If it ends with an error, see [When it does not start](#when-it-does-not-start).

The panel listens only on `127.0.0.1:8080`, so nobody can reach it from outside yet. Check it from the same machine:

```bash
curl http://127.0.0.1:8080/actuator/health
```

The answer is `{"status":"UP"}`, possibly with more after it.

## 3. Put HTTPS in front of it

The panel needs a reverse proxy that receives the visitors with HTTPS. Below are two examples; any other proxy works if
it follows these rules.

> **The proxy must tell the panel the real IP address of the visitor,** in the header `X-Forwarded-For`, and must
> **replace** what the visitor sent in it. Only the address: not `address:port`.
>
> After 5 failed logins the panel blocks an IP address for 15 minutes. If the header is missing or is not an address,
> all visitors look like the same one, and **a stranger who fails 5 logins locks you out too**. If the proxy passes on
> the header of the visitor unchanged, a stranger can invent a new address for each attempt, and is never blocked.

- The panel believes that header only when the connection comes from a private address (`10.x`, `172.16.x` to
  `172.31.x`, `192.168.x`, `100.64.x` to `100.127.x`, or the machine itself). So the proxy must reach the panel over one
  of those.
- **Never open the panel's port to the internet,** neither with `BIND_ADDRESS` nor in a firewall: without a proxy there
  is no HTTPS, and visitors could choose the address that the panel sees. Ports published by Docker are open even if
  `ufw` says no.
- **If the proxy runs in Docker, look at the DNS records of the panel's name.** With an `AAAA` record visitors can come
  over IPv6, but the networks of Docker have only IPv4 unless you say otherwise: the proxy then sees all of those
  visitors as one address of Docker, like `172.18.0.1`. Delete the `AAAA` record, or turn on [IPv6 in
  Docker](https://docs.docker.com/engine/daemon/ipv6/) for the network of the proxy.

### Caddy, on the same machine

[Caddy](https://caddyserver.com/docs/install) gets the HTTPS certificate by itself, and sends the header in the right
way without any setting. Ports 80 and 443 must be open to the internet, and the name must already point to this machine.
Add this to `/etc/caddy/Caddyfile`:

```caddyfile
panel.example.com {
	reverse_proxy 127.0.0.1:8080
}
```

Then load it:

```bash
sudo systemctl reload caddy
```

### Nginx Proxy Manager, in Docker on the same machine

A container cannot reach `127.0.0.1` of the machine, so the panel joins the network of Nginx Proxy Manager. Find the
name of that network (here the container is called `npm`; `docker ps` shows the name of yours):

```bash
docker inspect -f '{{range $name, $_ := .NetworkSettings.Networks}}{{$name}} {{end}}' npm
```

Create a file `compose.override.yaml` next to `compose.yaml`, with that name in place of `npm_default`:

<!-- test: override -->
```yaml
services:
  app:
    networks:
      default:
      proxy:
        aliases: [sidus-control]
networks:
  proxy:
    external: true
    name: npm_default
```

Apply it:

```bash
docker compose up -d --wait
```

Now add a *Proxy Host* in Nginx Proxy Manager:

- **Details:** domain `panel.example.com`, scheme `http`, forward host name `sidus-control`, forward port `8080`.
- **SSL:** request a new certificate, and turn on *Force SSL*.
- **Advanced** (the gear): paste this. By default Nginx Proxy Manager adds the address to what the visitor sent; this
  replaces it.

  ```nginx
  location / {
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-For $remote_addr;
    proxy_pass $forward_scheme://$server:$port$request_uri;
  }
  ```

### A proxy on another machine

Set `BIND_ADDRESS` in `.env` to the private address of this machine (for example `10.0.0.5`), run
`docker compose up -d --wait`, and let the proxy forward to that address and port 8080. Everyone on that private network
can then open the panel without the proxy, and choose the address it sees: allow only the proxy in the firewall of your
provider or of the network.

## 4. First access

Open the address of the panel. The page asks for a setup code, so that nobody else can create the account before you. It
is in the log:

<!-- test: setup-code -->
```bash
docker compose logs app | grep "setup code" | tail -n 1
```

Then choose a username and a password, scan the QR code with an authenticator app on your phone, and type the 6 digits
it shows. There is one account only.

**Check that the panel sees your real IP address.** Open *Activity*: next to "Account created" there must be the public
address of the device you are using (a page like <https://icanhazip.com> shows it). If there is no address, or one like
`172.18.0.1` although you came from the internet, go back to [step 3](#3-put-https-in-front-of-it). If it happens from
some devices only, those come over IPv6: see there what it says about the `AAAA` record. It also happens when the proxy
itself runs in rootless Docker, which often hides the visitors' addresses: run the proxy outside Docker instead.

Next:

- [add your first server](add-server.md);
- [set up a backup](backup-restore.md);
- make sure that [you know when the panel stops](#know-when-something-stops).

## Update

The panel does not update itself.

1. Read the notes of the new version, and of those in between, in the
   [releases](https://github.com/sidussoftware/sidus-control/releases). If they say that `compose.yaml` changed,
   download it again as in step 1. Your own changes belong in `compose.override.yaml`, which no update touches.
2. [Make a backup](backup-restore.md#back-up). You cannot go back to an older version without it: the update changes the
   database.
3. Write the new version in `.env` and start it, here with `0.2.0`:

   ```bash
   sed -i 's|^SIDUS_VERSION=.*|SIDUS_VERSION=0.2.0|' .env
   docker compose pull && docker compose up -d --wait
   ```

The servers keep working with the script that they already have. When it is time to run the installer on them again, the
notes say so and the panel shows "The script on this server is old": see [Run the installer
again](add-server.md#run-the-installer-again).

To go back: write the old version in `.env`, then [restore the backup](backup-restore.md#restore) that you made before
the update.

## Change the password, or lost phone or password

The panel has no page for this. You delete the account from the machine where the panel runs, and do the [first
access](#4-first-access) again. Your servers and their history stay.

<!-- test: reset-account -->
```bash
docker compose exec -T db psql -U sidus -v ON_ERROR_STOP=1 -c "BEGIN; DELETE FROM accounts; DELETE FROM spring_session; COMMIT;" &&
  docker compose restart app && docker compose up -d --wait &&
  docker compose logs app | grep "setup code" | tail -n 1
```

The last line shows the new setup code. The second `DELETE` closes the sessions that are still open: do not leave it
out.

**If *Activity* shows "Logins blocked for 15 minutes" and it was not you, change the password now.** That line appears
only when somebody typed the right password 5 times in a row with a wrong 6-digit code: they know your password, and
only the code kept them out. If you use that password somewhere else, change it there too.

"Failed login" without that line is normal for a page on the internet.

## Know when something stops

A panel that is off cannot tell you that it is off. Use a service outside your servers, for example
[healthchecks.io](https://healthchecks.io) or [Uptime Kuma](https://github.com/louislam/uptime-kuma) on another machine.

- **The panel:** let a monitoring service open `https://panel.example.com/actuator/health` every few minutes, and warn
  you if it does not answer with the status 200. This address needs no login and shows only whether the panel works.
- **Each server:** let the server itself send a signal, so that you hear about it also when the panel is off. Create a
  check that expects a signal every 5 minutes, and put its address in place of `https://hc-ping.com/your-check-id`. On
  the server:

  ```bash
  echo '*/5 * * * * root curl -fsS -m 10 --retry 3 -o /dev/null https://hc-ping.com/your-check-id' | sudo tee /etc/cron.d/alive
  ```

  This needs `cron`, which some small installations do not have.

## When it does not start

- `required variable … is missing a value: set it in .env`: fill in that setting, then run `docker compose up -d --wait`
  again.
- `container … is unhealthy`: the reason is at the end of the log.

  ```bash
  docker compose logs app --tail 20
  ```

  Docker keeps trying to start the panel, so the same message can be there more than once. Correct `.env`, then run
  `docker compose up -d --wait`.
- `password authentication failed for user "sidus"`, in the same log: `POSTGRES_PASSWORD` is not the one of the first
  start. Put the old one back. If you no longer have it, see [If you lost the
  .env](backup-restore.md#if-you-lost-the-env).
- `port is already allocated` or `address already in use`: another program uses port 8080. Choose another `PORT` in
  `.env`, and use it in the proxy too.

Do not set the log level of the web part (`org.springframework.web`) to `DEBUG` to look for a problem: it writes
passwords to the log.

## Uninstall

On each server run `sudo sidus-setup --remove`. Then, on the machine of the panel, this deletes the panel **and all its
data**:

```bash
docker compose down -v
```
