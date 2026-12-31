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

Tech stack:

- Backend: Java 25, Spring Boot, PostgreSQL 17, Flyway
- Frontend: React, TypeScript, Vite

### Getting started

You need Docker, Java 25 and the Node version in `.nvmrc`.

```bash
cp backend/.env.example backend/.env

# Terminal 1: backend (starts the database container too)
cd backend && ./mvnw spring-boot:run

# Terminal 2: frontend, on http://localhost:5173
cd frontend && npm ci && npm run dev
```

### Commands

| Where       | Command                                                       | What it does                  |
| ----------- | ------------------------------------------------------------- | ----------------------------- |
| `backend/`  | `./mvnw verify`                                               | Format check and tests        |
| `backend/`  | `./mvnw spotless:apply`                                       | Format Java                   |
| `backend/`  | `docker compose down -v`                                      | Reset the development database |
| `frontend/` | `npm run lint && npm run typecheck && npm test && npm run build` | All checks                    |
| root        | `docker build -f backend/Dockerfile .`                        | Build the image               |
| root        | `server/test/run.sh ubuntu:24.04`                             | Test the server installer     |
| root        | `install/test.sh`                                             | Test the installation of the panel; the file says how to build its image first |
| root        | `e2e/run.sh`                                                  | Test everything together in a browser; the same image is needed first |

API docs (profile `dev` only): <http://localhost:8080/swagger-ui.html>
