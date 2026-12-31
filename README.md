# Sidus Control

A self-hosted panel that shows the state of your Linux servers and their containers.

![The overview: two servers with CPU, RAM, disk and network, and the list of their containers, one of which is failing its health check](docs/overview.png)

**Status:** first release, still young. The panel only reads: it shows the state of the servers with 30 days of
history, and their containers. It does not install, update or restart anything, and sends no alerts. Those are the
next stages.

## How it works

Every 60 seconds the panel connects to each server over SSH and asks for its state. That is the only thing its
key can do there: no shell, no administrator rights. You put the small script that answers on each server
yourself, and the panel cannot change it. One account protects the panel, with a password and a 6-digit code.

More, with diagrams: [from a new server to its data on the page](docs/data-flow.md) · [how the installer
works](docs/installer.md), the script that you run on each server · [security](docs/security.md): what happens if somebody
gets into the panel · [architecture](docs/architecture.md): how the code is divided, and why.

## Install

You need a Linux machine with Docker, about 1 GB of free memory, and an HTTPS proxy in front (the guide shows how).

1. [Install the panel](docs/install.md)
2. [Add your servers](docs/add-server.md): Debian 12 and 13, Ubuntu 22.04 and 24.04 are tested; Docker on them is optional
3. [Set up the backup](docs/backup-restore.md)

Also: [personal data](docs/privacy.md) · [report a security problem](SECURITY.md) · [changes](CHANGELOG.md)

## License

Copyright © 2026 Sidus Software. [GNU Affero General Public License, version 3 only](LICENSE) (`AGPL-3.0-only`).

## Development

Java 25 with Spring Boot, PostgreSQL 17, React with TypeScript, and Bash for the servers.

[Contributing](CONTRIBUTING.md) explains how to start the project on your computer, add a server to try it with, run the
checks and send a change. [Architecture](docs/architecture.md) explains how the code is divided.
