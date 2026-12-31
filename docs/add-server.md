# Add a server

You tell the panel about the server, run an installer there, and confirm that the panel reached the right machine. It
takes about five minutes for each server. The machine where the panel runs is added in the same way.

- [Requirements](#requirements)
- [Add it](#add-it)
- [What the installer changes](#what-the-installer-changes)
- [Accept the panel only from its address](#accept-the-panel-only-from-its-address)
- [Run the installer again](#run-the-installer-again)
- [See the fingerprint again](#see-the-fingerprint-again)
- [When something goes wrong](#when-something-goes-wrong)
- [Remove a server](#remove-a-server)

## Requirements

- Linux with systemd, on amd64 or arm64. Tested on Debian 12 and 13, Ubuntu 22.04 and 24.04. Others can work, but we do
  not test them.
- OpenSSH 8.2 or newer, `sudo`, `curl` and `jq`. The installer tells you what is missing and stops: it installs no
  packages. On Debian and Ubuntu:

  ```bash
  sudo apt install curl jq
  ```

- The panel must reach the SSH port of the server. If there is a firewall, allow that port from the address of the
  panel. No other port is needed.
- Docker is optional. A normal installation and a rootless one both work. Without Docker you see only the state of the
  server.

## Add it

**1. In the panel** choose *Add server* and describe it: name, address, SSH port, how Docker runs, and its role. The
panel then shows a configuration line. Leave that page open.

- The address is the one where the panel finds the server. For the machine where the panel itself runs, use its normal
  IP address: `localhost` and `127.0.0.1` would mean the container of the panel.
- If you do not know how Docker runs: `docker info -f '{{.SecurityOptions}}'` contains `rootless` when it is rootless.
  The *Docker user* is then the one who runs it.
- The role says whether the server is prepared to host apps. For now the panel only reads, with both roles.

**2. On the server,** open **two** SSH sessions and keep the second one open until you have finished. The installer
changes the SSH configuration, and checks it before using it. If something goes wrong all the same, that session is your
way back in.

Download the installer of the **same version as the panel**, which is `SIDUS_VERSION` in its `.env`. Always take these
commands from here, on GitHub, and never from a page of the panel: this way, somebody who gets into your panel cannot
make you run something else as administrator.

```bash
VERSION=0.1.2
curl -fLO "https://github.com/sidussoftware/sidus-control/releases/download/v$VERSION/sidus-setup.sh"
curl -fLO "https://github.com/sidussoftware/sidus-control/releases/download/v$VERSION/sidus-setup.sh.sha256"
sha256sum -c sidus-setup.sh.sha256
```

The last command must answer `sidus-setup.sh: OK`: the file arrived complete. It is a readable Bash script, if you want
to look at it first. Run it:

```bash
sudo bash sidus-setup.sh
```

Paste the configuration line, read the summary and type `yes`. At the end it prints `Host fingerprint: SHA256:…`.

**3. In the panel** press *Check the connection*, and compare the fingerprint with the one of the installer. If they are
the same, confirm. If they are different, stop: another machine may be answering at that address.

The first values arrive within a minute. Try a new SSH login to the server before you close the second session.

## What the installer changes

| On the server | What it is for |
|---|---|
| User and group `sidus`, without a password | The panel logs in as this user |
| `/etc/sidus/` | The settings, and the public key of the panel |
| `/etc/ssh/sshd_config.d/20-sidus.conf` | The user `sidus` can run only one program: no shell, no tunnels |
| `/usr/local/bin/sidus-gate` | That program. It accepts only the word `status` |
| `/usr/local/bin/sidus-containers` | Reads the containers, without their environment variables |
| `/etc/sudoers.d/sidus` | Lets `sidus` run only `sidus-containers` as the Docker user. Not there without Docker |
| `/usr/local/sbin/sidus-setup` | A copy of the installer, to remove everything later |
| The apps folder, only with the role "Prepared to host apps" | Created if it is missing. Its content is never touched |

What the script does, step by step and why, is in [How the installer works](installer.md).

It never installs packages, opens ports in a firewall, or changes how other users log in. The panel gets no
administrator rights and cannot update the script: only you can, by running the installer again.

Good to know:

- If the server already limits who can log in with `AllowUsers` or `AllowGroups`, the installer adds `sidus` there. The
  other users stay.
- The installer makes SSH read its configuration again. If somebody had changed that configuration and not loaded it
  yet, **those changes start to count too**. Open sessions stay open.
- With normal Docker, the apps folder is created by root. If other users can write in one of the folders above it, the
  installer refuses. Create it yourself first, for example `sudo mkdir -p /data/apps`, and run the installer again.

## Accept the panel only from its address

This is optional, and a good idea if the panel has a fixed address: the servers then refuse its key from anywhere else,
so a stolen key works only from those addresses.

Write the addresses in `.env`, in the folder of the panel, separated by commas:

```bash
sed -i 's|^PANEL_ADDRESSES=.*|PANEL_ADDRESSES=192.0.2.10,172.18.0.0/16|' .env
docker compose up -d --wait
```

From now on they are in every configuration line, as `from=`. For a server that you added before, [create a new line and
run the installer again](#run-the-installer-again).

What counts is **the address of the panel as the server sees it**:

- **Other servers** see the public address of the panel's machine, or its private one if you use a private network. To
  be sure, add one server without this limit, then look on that server at the address after `from`:

  ```bash
  sudo journalctl -u ssh | grep "Accepted publickey for sidus" | tail -n 1
  ```

- **The machine where the panel runs, with normal Docker,** sees the network of the panel's container. Without it in the
  list, this machine refuses the panel. In the folder of the panel, this prints it. If it prints more than one, write
  all of them:

  ```bash
  docker inspect -f '{{range $name, $_ := .NetworkSettings.Networks}}{{println $name}}{{end}}' "$(docker compose ps -q app)" |
    xargs docker network inspect -f '{{(index .IPAM.Config 0).Subnet}}'
  ```

  Docker can choose another network after `docker compose down`. If the panel cannot get into its own machine any more,
  look again.
- **The machine where the panel runs, with rootless Docker,** sees its own address: the one that you wrote in the panel
  for that server. The key is then also accepted from any program on that machine.

## Run the installer again

You can run it as many times as you like. You need it to:

- change the role, how Docker runs or the apps folder;
- change the addresses that the panel is accepted from;
- update the script, when the panel shows "The script on this server is old";
- let the panel in again after you reinstalled the server, or after the panel lost its SSH key.

In the panel open the server, then *Edit*, then *New configuration line*, and create the line. On the server, download
the installer and run it as in [Add it](#add-it), step 2, and paste the new line. The history stays.

**If you reinstalled the server,** its identity has changed too, and the panel stops reading it. After the installer,
open the server in the panel, choose *Check and confirm*, and compare the fingerprint again. If you did not reinstall
anything, find out first why the identity changed.

## See the fingerprint again

On the server:

```bash
sudo ssh-keygen -y -f /etc/ssh/ssh_host_ed25519_key | ssh-keygen -lf -
```

It is the part that begins with `SHA256:`. If your SSH configuration has its own `HostKey` lines, use the ed25519 file
named there.

## When something goes wrong

If the installer stops, it says why, and what to do. "Nothing was changed" means just that.

These are the messages of the panel:

### The server is not answering

The panel gets no answer from SSH. Check on the server that SSH runs (`systemctl status ssh`), then the address, the
port and the firewalls, also the one of your provider.

- After some failed attempts, newer versions of OpenSSH, and programs like fail2ban, refuse an address for some minutes.
  Wait, then check once.
- For the machine where the panel runs, its firewall must allow the SSH port also from the [network of the
  containers](#accept-the-panel-only-from-its-address).
- Containers usually have no IPv6. If the server has only an IPv6 address, first turn on [IPv6 in
  Docker](https://docs.docker.com/engine/daemon/ipv6/) for the network of the panel.

### No recent reading

The panel has not read the server for more than 3 minutes, and does not know whether the server or the panel is the
cause. The values that you see are old.

- If you have just started the panel again, wait a minute: it reads all the servers by itself.
- If the message stays, look at the log of the panel, in its folder: `docker compose logs app --tail 50`. If it does not
  say why, start the panel again with `docker compose restart app`.

### If the panel runs in rootless Docker, it cannot reach addresses that start with 10.0.2

Rootless Docker uses the network `10.0.2.0/24` for itself. Use another address of the server, for example its public one
or its name.

### The server answers but does not let the panel in

- The installer was not run on this server, or it was run with the line of another panel: run it with the line of this
  server.
- The line has a `from=` without the address of the panel. On the server, `sudo journalctl -u ssh | tail` shows the
  address that was refused. See [Accept the panel only from its address](#accept-the-panel-only-from-its-address).
- The panel lost its SSH key, for example because you moved it to another machine: [run the installer
  again](#run-the-installer-again).

### The identity of the server has changed

Normal if you reinstalled the server or made new SSH keys on it: see [Run the installer
again](#run-the-installer-again). Otherwise another machine may be answering at that address. Until you confirm, the
panel does not read the server.

### Not confirmed: the server now shows a different fingerprint

The identity changed between the check and your confirmation. Check again, and compare with the [fingerprint on the
server](#see-the-fingerprint-again).

### The panel got into the server, but the script failed or took too long

The server may be overloaded: try again. If it stays, run the installer again.

### The panel does not understand the server's answer

Run the installer of the same version as the panel. The message also appears when the SSH server at that address has no
ed25519 key, or is not the one you meant: check the address and the port.

### Docker is not answering on this server

The values of the server still arrive, the containers do not. On the server, `docker ps` as the Docker user must work.
With rootless Docker, `sudo loginctl enable-linger` with the name of that user keeps it running when nobody is logged
in. If you chose the wrong kind of Docker, create a [new configuration line](#run-the-installer-again).

### The script on this server is old

Not urgent: the panel still reads it. [Run the installer again](#run-the-installer-again) when you have time.

## Remove a server

In the panel open the server and choose *Remove server*: this deletes its history. Then, on the server:

```bash
sudo sidus-setup --remove
```

It removes everything in [the table above](#what-the-installer-changes) except the apps folder. The order does not
matter. If you forget the second step, the panel stops reading the server, but its key still opens the door there.
