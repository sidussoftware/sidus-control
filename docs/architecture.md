# Architecture

How Sidus Control is built: the parts, how the code is divided, the API, the database, and the reasons behind the main
choices. It is for whoever wants to read or change the code.

Other pages go deeper into one part, and are not repeated here: [the way of the data](data-flow.md), [the
installer](installer.md), [security](security.md).

- [In short](#in-short)
- [The parts](#the-parts)
- [The repository](#the-repository)
- [The backend](#the-backend)
- [The API](#the-api)
- [The database](#the-database)
- [What runs by itself](#what-runs-by-itself)
- [The interface](#the-interface)
- [The main choices, and why](#the-main-choices-and-why)
- [Known limits](#known-limits)
- [How it is checked and released](#how-it-is-checked-and-released)
- [Where to start for a change](#where-to-start-for-a-change)

## In short

- **One program and one database.** The Java program answers the browser, reads the servers and serves the pages. All
  that lasts is in PostgreSQL, except the SSH key.
- **Nothing stays running on the servers.** Two small Bash programs start when the panel asks, answer and end.
- The code is divided **by feature**, not by technical layer: what concerns containers is in one package.
- Java 25 with Spring Boot 4, PostgreSQL 17, React 19 with TypeScript, Bash for the servers.

## The parts

```mermaid
flowchart LR
    browser["Browser<br/>React pages"] -- "HTTPS" --> proxy["HTTPS proxy<br/>(yours)"]
    subgraph compose["Docker Compose"]
        subgraph app["Container app, one Java process"]
            web["Web: pages and API"]
            collector["Collector,<br/>every minute"]
        end
        db[("Container db<br/>PostgreSQL")]
        key[/"Volume with<br/>the SSH key"/]
    end
    proxy --> web
    web --> db
    collector --> db
    key --- collector
    collector -- "ssh" --> servers["Your servers<br/>sidus-gate"]
```

The two halves of the Java process hardly talk to each other: the collector writes in the database, and the web part
reads from there. So a page is as fast with a server that does not answer as with one that does. The web part uses SSH
only when you add a server and press *Check the connection* or confirm it.

## The repository

| Folder | What is in it |
|---|---|
| `backend/` | The Java program, and the `Dockerfile` of the only image |
| `frontend/` | The pages. The build puts them inside the Java program |
| `server/` | The installer for the servers, the format of their answer (`status.schema.json`), and their tests |
| `install/` | `compose.yaml` and `.env.example` for whoever installs the panel, and their test |
| `e2e/` | The test of everything together, in a browser |
| `docs/` | The guides. `docs/superpowers/` holds the design of the first stage, in Italian |
| `.github/` | The automatic checks and the release |

## The backend

Everything is under `io.github.sidussoftware.siduscontrol`, one package for each feature:

| Package | What it does |
|---|---|
| `account` | First access, login, session, 6-digit codes |
| `server` | The servers: add, change, remove, confirm, and store each reading |
| `container` | The last known state of the containers, and the rules that say which ones are to be checked |
| `metrics` | Percentages and rates from two readings, history and charts |
| `activity` | The list of logins and changes |
| `collector` | Starts the readings every minute, and the cleanup every night |
| `ssh` | Runs `ssh`, and explains why it failed |
| `status` | Turns the answer of a server into checked Java objects |
| `config` | Settings, web security, format of the errors |

An arrow means "uses":

```mermaid
flowchart TD
    collector --> server
    collector --> metrics
    collector --> activity
    collector --> account
    server <--> container
    server --> metrics
    server --> activity
    container --> metrics
    account --> activity
    metrics --> status
    server --> ssh
    status --> ssh
```

Some arrows are left out to keep it readable: `account`, `activity`, `server` and `ssh` also use `config`; `collector`
also uses `ssh` and `status`; `server` and `container` also use `status`. There is one circle: `server` stores the
containers through `container`, which in turn needs the status of the server, because the containers of one that does not
answer are *unknown*.

**Inside a package** a request goes controller → service → repository:

- The **controller** knows about HTTP: address, body, status code. It holds no rules.
- The **service** has the rules, and decides what must be stored together. `metrics` has none: its only call just reads.
- The **repository** talks to the database. JPA for most things, plain SQL for the measures, which need the functions of
  PostgreSQL for time intervals.
- What enters and leaves the API are `record`s, never the objects of the database. Their fields are checked before the
  code sees them.
- Classes are visible only inside their package, unless another one needs them.

**When two things happen at once.** You can rename a server while the collector is reading it. For this reason a change
from the pages is a single `UPDATE` of its own columns, and a reading locks the row and is stored only if
the address, the port, the host key and the status are still those that it started with. Rules like "one account only" and "no two servers with the same name"
are also constraints of the database, which holds even with two requests in the same instant.

## The API

It is under `/api/v1`, for the pages of the panel. It can change with any version: do not build on it yet.

| Call | What it does |
|---|---|
| `GET /auth/setup` | Is there no account yet? |
| `POST /auth/setup/start` | With the setup code: a new secret for the authenticator app |
| `POST /auth/setup` | Creates the account and logs in |
| `POST /auth/login/start` | Are the username and the password right? Opens nothing |
| `POST /auth/login`, `POST /auth/logout` | Login and logout |
| `GET /auth/me`, `PUT /auth/me/language` | Who is logged in; changes the language |
| `GET /servers`, `GET /servers/{id}` | Servers with their status and last values |
| `POST /servers` | Adds one, and answers with the configuration line |
| `PUT /servers/{id}`, `DELETE /servers/{id}` | Changes name, address and port; removes it from the panel |
| `POST /servers/{id}/config-line` | Changes role, Docker and folder; a new configuration line |
| `POST /servers/{id}/probe` | Tries the connection and shows the fingerprint. Stores nothing |
| `POST /servers/{id}/confirm` | Accepts that fingerprint |
| `GET /servers/{id}/metrics?range=24h` | History: `1h`, `6h`, `24h`, `7d` or `30d`, in about 360 points at most |
| `GET /containers`, `GET /containers?serverId=…` | Containers |
| `GET /activities?page=0` | Activity, newest first |

`GET /actuator/health` is outside, for monitoring. In development the API describes itself at
<http://localhost:8080/swagger-ui.html>; an installed panel does not have that page.

**Errors** have one format, [Problem Details](https://www.rfc-editor.org/rfc/rfc9457), with a `code` that never changes:

```json
{ "status": 409, "title": "Conflict", "detail": "Another server has this name", "code": "NAME_TAKEN", "field": "name" }
```

The `detail` is for whoever reads the code or the network traffic. The pages translate the `code`, so no text of the
interface is in the backend. Without a login the answer is `401`, never a redirect.

## The database

```mermaid
erDiagram
    servers ||--o{ metric_samples : "one a minute, 30 days"
    servers ||--o{ containers : "last state only"
    servers {
        uuid id
        text name
        text address
        text host_key "null until confirmed"
        text status
        timestamptz last_contact_at
    }
    metric_samples {
        uuid server_id
        timestamptz sampled_at
        float8 cpu_percent "null if not known"
        bigint memory_used
        bigint disk_used
        float8 rx_bytes_per_second "null if not known"
    }
    containers {
        uuid server_id
        text docker_id
        text name
        text status
        float8 cpu_percent "null if not known"
    }
    accounts {
        uuid id
        text username
        text password_hash
        text totp_secret "encrypted"
    }
    activities {
        uuid id
        text type
        text ip
        timestamptz created_at
    }
```

The main columns only. `accounts` has at most one row, and `activities` keeps 30 days; neither is tied to the servers, so
the activity stays when you remove one. Two more tables, `spring_session` and `spring_session_attributes`, hold the open
sessions.

- The schema changes only with the files in `backend/src/main/resources/db/migration`, which Flyway applies in order when
  the panel starts. A file that was released is never edited: a new one corrects it. At the start the program also checks
  that its classes match the tables, and stops if they do not.
- Names are plural and in `snake_case`. Times are in UTC; the browser shows them in your time zone. The `id`s are UUID
  version 7, which are created in order of time.
- **What is not known is `NULL`, never zero.** A chart shows a gap where there was no reading.
- One server writes 43,200 measures in 30 days. After that the number stays the same, because each night deletes as many
  as the day has added.

## What runs by itself

| When | What | Where |
|---|---|---|
| At the start | Applies the changes to the database, makes the SSH key if there is none, writes the setup code in the log if there is no account | Flyway, `ssh/PanelKey`, `account/SetupCode` |
| At the start and at second 30 of every minute | Reads all the servers at the same time, never the same one twice at once | `collector/Collector` |
| Every night at 03:40 UTC | Deletes measures and activity older than 30 days | `collector/Cleanup` |

Each reading has a virtual thread of its own: they cost little, and a slow server does not delay the others. An error on
one never stops the rest.

## The interface

React pages that ask the API for everything. In `frontend/src`:

| Folder | What is in it |
|---|---|
| `api/` | The only place that calls the API: errors, CSRF token, clock of the server, refresh every 30 seconds |
| `features/` | One folder for each page: `overview`, `server`, `add-server`, `activity`, `auth` |
| `components/` | What more than one page uses |
| `i18n/` | The texts, in `en.json` and `it.json`, and how numbers and dates are written |

- The status of a server and of a container is decided in the backend. The pages only show it, so there is one rule and
  not two.
- The library for the charts is as large as all the rest, so it is loaded only on the page of a server.
- The style is one plain CSS file, without a library of components.
- The language is that of the browser until you log in, then the one of the account.

## The main choices, and why

| Choice | Instead of | Why |
|---|---|---|
| Script over SSH | A program always running on each server | No certificates, no extra memory, nothing to update by itself, and no new open port. The price: the panel has one key for all the servers, so what the key can do is limited on each of them |
| An installer that you run | Administrator access given to the panel | The most powerful credentials never pass through the panel |
| The `ssh` program | A Java library | It is the same OpenSSH that is on the servers and that you can try by hand |
| One process | A web part and a separate reader | One thing to install, watch and update. For the size it is made for, it is enough |
| PostgreSQL for the measures too | Prometheus and Node Exporter | One database to keep and to back up, and a few numbers a minute are enough here |
| Percentages computed in the panel | In the script | The script stays small, and a wrong formula is corrected without touching the servers |
| Sessions in the database | In memory | An update of the panel does not log you out |
| Pages inside the Java program | A separate web server | One image, one address, no calls between different sites |

## Known limits

- **One panel at a time.** The last readings, the attempts of each address and the setup code are in memory: two copies
  of the panel on the same database would both read the servers, and get in each other's way.
- **Designed for up to 20 servers.** More can work, but we do not test it.
- **One account,** without roles.
- After a restart of the panel, CPU and network miss for a minute, because the reading before was in memory.
- An update of the panel stops it for the time it needs to start. The servers do not notice.

## How it is checked and released

| Check | What it tries |
|---|---|
| `backend`: `./mvnw verify` | Rules and calculations alone; API, login and queries against a real PostgreSQL; SSH against a real `sshd` |
| `frontend`: `npm test` | The pages as a person uses them, with invented answers of the API; both languages complete; accessibility |
| `server/test/` | The installer on four systems, then with a real Docker, normal and rootless |
| `install/test.sh` | Installation, backup and restore, with **the same commands that are in the guides** |
| `e2e/run.sh` | Everything together: panel, server and browser, from the first access to a server that stops |

GitHub runs all of them for every change. A new version number in `backend/pom.xml` on `main` builds the image for amd64
and arm64 and prepares a draft release. A person looks at it and publishes it. Nothing is installed anywhere by itself.

## Where to start for a change

- **A new value from the servers:** `server/sidus-setup.sh` and `status.schema.json`, then `status/StatusReport`, a new
  migration if it is stored, and the page. Raise the version of the script, there and in `server/Server`, and make the
  panel accept the servers that do not send the new value yet.
- **A new rule for the containers:** `container/ContainerRules`, and its test.
- **A new error:** throw an `ApiException` with a new `code`, and add `errors.<code>` to both languages.
- **A new page:** a folder in `frontend/src/features`, and its route in `App.tsx`.
- **A new setting:** `config/AppProperties` and `backend/.env.example`; if whoever installs the panel needs it, also
  `install/compose.yaml` and `install/.env.example`.

How to start the project on your computer, and the rules for a change, are in [Contributing](../CONTRIBUTING.md).
