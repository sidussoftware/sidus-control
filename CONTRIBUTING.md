# Contributing

Thank you for wanting to help. A clear report of a problem is worth as much as code.

- [Report a problem or propose something](#report-a-problem-or-propose-something)
- [Start the project](#start-the-project)
- [Add a server to try it with](#add-a-server-to-try-it-with)
- [Run the checks](#run-the-checks)
- [Rules for the code](#rules-for-the-code)
- [Send a change](#send-a-change)

## Report a problem or propose something

- **A security problem:** never in a public issue. [SECURITY.md](SECURITY.md) says how to report it privately.
- **Anything else:** [open an issue](https://github.com/sidussoftware/sidus-control/issues). For a problem, write the
  version of the panel (`SIDUS_VERSION` in its `.env`), the system of the server, what you did, what you expected and what
  happened.
- Before you paste logs or screenshots, replace the names, addresses and domains of your servers with invented ones. Never
  paste the `.env` file, the setup code or the configuration line.

For a small fix, send the change directly. For anything larger, such as a new feature, a new dependency or a new
language, open an issue first, so that nobody works for nothing. The next stages (installing apps, updating them, alerts)
are still to be designed.

## Start the project

You need:

- Docker with Compose
- Java 25
- the Node version written in `.nvmrc`
- `ssh` and `ssh-keygen`, which the panel runs
- the ports 5173, 8080, 5432 and 2222 free

We work on Linux. macOS, and Windows with WSL, should work too, but we have not tried them.

All the commands of this page start from the root of the repository. In a first terminal, the backend. It also starts
its database in a container:

```bash
cp backend/.env.example backend/.env
cd backend && ./mvnw spring-boot:run
```

In a second terminal, the pages:

```bash
cd frontend && npm ci && npm run dev
```

Open <http://localhost:5173>. The page asks for a **setup code**, which is in the first terminal, in the line with
`setup code:`. For the 6-digit codes you need an authenticator app, as with a real panel.

- A change to the pages shows at once. After a change to the Java code, stop the first command and start it again.
- The API describes itself at <http://localhost:8080/swagger-ui.html>.
- To start again from an empty panel, stop the backend and delete its database:

  ```bash
  cd backend && docker compose down -v
  ```

## Add a server to try it with

Do not use a real server for your tests. This container is a small Ubuntu with systemd and an SSH server, the same one
that the automatic tests use. It can be reached only from your computer:

```bash
docker build -t sidus-dev-server --build-arg BASE=ubuntu:24.04 server/test
docker run -d --name sidus-dev-server --privileged --cgroupns private --tmpfs /run --tmpfs /tmp \
  -p 127.0.0.1:2222:22 -v "$PWD/server:/server:ro" sidus-dev-server
```

It has no Docker inside, so this gives it an invented one, with a few containers in different states:

```bash
docker exec -d sidus-dev-server python3 /server/test/fake-docker.py /var/run/docker.sock
```

Now, in the panel, choose *Add server*. The address is `localhost`, the SSH port is `2222`, and the rest stays as it is.
The next page shows a configuration line. Do not download the installer: run the one of your copy, paste the line when
it asks, and type `yes` to go on.

```bash
docker exec -it sidus-dev-server bash /server/sidus-setup.sh
```

Press *Check the connection* and confirm the fingerprint. The first values arrive within a minute, and CPU and network a
minute later. After a change to the installer, run the last command again.

`--privileged` gives the container wide rights on your computer: systemd needs them. Remove it when you have finished:

```bash
docker rm -f sidus-dev-server
```

## Run the checks

Run those of the part that you changed. GitHub runs all of them on every pull request, in about 7 minutes.

| You changed | Run | Needs Docker |
|---|---|---|
| `backend/` | `cd backend && ./mvnw verify` | yes |
| `frontend/` | `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` | no |
| `server/` | `server/test/run.sh ubuntu:24.04`, and the same with `ubuntu:22.04`, `debian:12` and `debian:13` | yes |
| `install/` or the guides in `docs/` | `install/test.sh`, after building the image | yes |
| Something that crosses several parts | `e2e/run.sh`, after building the image. It takes about 5 minutes | yes |

The last two use the image of the panel, made from your copy:

```bash
docker build -f backend/Dockerfile -t ghcr.io/sidussoftware/sidus-control:test .
```

While you work, a single test is faster:

```bash
(cd backend && ./mvnw test -Dtest=ServerIT)
(cd frontend && npm test -- src/i18n)
server/test/run.sh ubuntu:24.04 10-config-line
```

If a check complains only about the format, this corrects it:

```bash
(cd backend && ./mvnw spotless:apply)
(cd frontend && npm run format)
```

The commands of the guides that have `<!-- test: … -->` above them are run by `install/test.sh`: if you change one, that
test tells you whether it still works. For scripts, use also [ShellCheck](https://www.shellcheck.net/).

Do not run `server/test/real-docker.sh` on your computer: it installs the script there and changes its SSH server. It is
for the machines of GitHub, which are thrown away.

## Rules for the code

[Architecture](docs/architecture.md) explains how the code is divided, and [where to start for a
change](docs/architecture.md#where-to-start-for-a-change).

**Safety comes first,** because whoever installs the panel trusts it with their servers:

- The panel never gets administrator rights on a server, and cannot change the script that is there.
- The installer never closes out the other users of SSH, and installs no packages.
- Passwords, the content of `.env` files and the environment variables of the containers never go into the database, the
  logs, the answers of the API or the output of a script.
- What a server answers is not trusted: check it before using it.

**The rest:**

- Code, comments, commits and guides are in English. The pages are in English and Italian: every text is in both
  `en.json` and `it.json`, never in a component. If you do not know Italian, write that in the pull request and we help.
- A change of behaviour comes with a test that fails without it. Tests with a database use a real PostgreSQL.
- The database changes only with a new file in `backend/src/main/resources/db/migration`. Never edit one that is there.
- An error of the API has a `code`, which the pages translate.
- The pages work with a keyboard and a screen reader, and no state is shown by colour alone (WCAG 2.2 AA).
- A new setting goes into `backend/.env.example` with a comment and, if whoever installs the panel needs it, into
  `install/`.
- No real names, addresses or domains, not even in tests. Use `example.com`, `192.0.2.1` and `2001:db8::1`.

## Send a change

1. Make a fork, and a branch in it.
2. Make one change at a time. A small pull request is read sooner.
3. If whoever uses the panel notices the difference, add a line under *Unreleased* in the [changelog](CHANGELOG.md). If the
   guides are no longer right, correct them in the same change.
4. Open a pull request to `main`. Say what changes and why, and how you tried it. For the pages, add a screenshot.
5. The title follows [Conventional Commits](https://www.conventionalcommits.org/), like `fix: show the disk as df does`:
   all the commits become one, with that title.

If it is your first pull request, the checks may start only after one of us allows it. We decide what goes in and when a
version comes out, so leave the version number as it is.

Your contribution is published under the licence of the project, [AGPL-3.0-only](LICENSE), and stays yours.
