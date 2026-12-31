# From a new server to its data on the page

How a server is added, how the panel reads it every minute, and where each piece of data ends up. This page is for
whoever wants to know what happens underneath. To add a server, follow [Add a server](add-server.md).

- [Who talks to whom](#who-talks-to-whom)
- [1. Adding the server](#1-adding-the-server)
- [2. One reading, every minute](#2-one-reading-every-minute)
- [3. From the raw answer to the page](#3-from-the-raw-answer-to-the-page)
- [When a reading fails](#when-a-reading-fails)
- [Where it is in the code](#where-it-is-in-the-code)

## Who talks to whom

```mermaid
flowchart LR
    browser["Your browser"]
    subgraph machine["Machine of the panel"]
        proxy["HTTPS proxy"]
        app["Panel<br/>(holds the private SSH key)"]
        db[("PostgreSQL")]
    end
    subgraph server["Each server"]
        sshd["SSH server"]
        gate["sidus-gate<br/>accepts only: status"]
        containers["sidus-containers<br/>reads the containers"]
        docker["Docker"]
        system["Linux<br/>CPU, memory, disk, network"]
    end
    browser -- "HTTPS, every 30 s" --> proxy --> app
    app <--> db
    app -- "SSH, every 60 s" --> sshd --> gate
    gate --> system
    gate -- "sudo" --> containers --> docker
```

An arrow goes from the one who asks to the one who answers. **The panel always starts the connection.** A server never
contacts the panel, and nothing of Sidus Control stays running there between two readings.

## 1. Adding the server

There are two moments of trust, and a person is in the middle of both: the server learns which key may ask for its
state, and the panel learns which machine it should be talking to.

```mermaid
sequenceDiagram
    autonumber
    actor you as You
    participant panel as Panel
    participant db as PostgreSQL
    participant server as Server

    you->>panel: Name, address, port, Docker, role
    panel->>db: New server, PENDING, no identity yet
    panel-->>you: Configuration line,<br/>with the public key of the panel

    Note over you,server: On the server, as administrator
    you->>server: Run sidus-setup.sh and paste the line
    Note over server: Checks every field,<br/>creates the user sidus,<br/>its limits in SSH<br/>and the two scripts
    server-->>you: Fingerprint of the server

    Note over you,server: Back in the panel
    you->>panel: Check the connection
    panel->>server: ssh-keyscan, which identity do you have?
    server-->>panel: Host key
    panel->>server: SSH with that identity only, "status"
    server-->>panel: State of the server
    panel-->>you: Fingerprint found (nothing is stored)
    Note over you: Compare the<br/>two fingerprints

    you->>panel: They match, add it
    panel->>server: ssh-keyscan again
    server-->>panel: Host key
    alt Same fingerprint that you confirmed
        panel->>db: Store the identity
        Note over panel,server: From now on the panel reads this server
    else Another one
        panel-->>you: Not confirmed, check again
    end
```

- The configuration line has nothing secret in it: the public key and your choices. The private key never leaves the
  panel.
- The installer does not contact the panel. The line and the fingerprint pass through you, so somebody between the two
  machines cannot change them.
- Until you confirm, the panel connects to the server only when you press *Check the connection*.

## 2. One reading, every minute

The panel reads all the confirmed servers at the same time: once when it starts, then at second 30 of every minute. A
slow server does not delay the others, and is never read twice at once.

```mermaid
sequenceDiagram
    autonumber
    participant panel as Panel
    participant sshd as SSH server
    participant gate as sidus-gate
    participant cont as sidus-containers
    participant db as PostgreSQL

    panel->>db: Which servers are confirmed?
    db-->>panel: Address, port, identity
    panel->>sshd: Log in as sidus,<br/>ask for "status"
    Note over panel,sshd: Only if the identity<br/>is the confirmed one
    sshd->>gate: The only program that sidus can run
    Note over gate: Reads the CPU<br/>and the uptime
    opt The server has Docker
        gate->>cont: Through sudo, as the Docker user
        Note over cont: Asks Docker,<br/>keeps only the<br/>chosen fields
        cont-->>gate: Containers, or DOCKER_UNREACHABLE
    end
    Note over gate: Reads memory,<br/>disk and network
    gate-->>panel: One JSON answer
    Note over panel: Checks all fields,<br/>compares with the<br/>reading before
    panel->>db: Store all of it, or nothing
```

| Limit | Value |
|---|---|
| To be let in by SSH | about 5 seconds |
| The whole reading | 20 seconds |
| To read the containers, on the server | 12 seconds |
| Size of the answer | 1 MB |

- What Docker knows about a container includes its passwords. `sidus-containers` picks a fixed list of fields **on the
  server**: environment variables never leave it.
- The panel does not trust the answer either. A missing field, a wrong type or a value out of range refuses all of it.
- If you removed the server or changed its address during the reading, the result is thrown away.

## 3. From the raw answer to the page

The server sends counters that only grow, such as the ticks of the CPU since it started. The panel computes the rest.

```mermaid
flowchart LR
    before["Reading before<br/>(in memory)"] --> compare
    now["Reading now"] --> compare["Compute<br/>the values"]
    compare --> samples[("metric_samples<br/>a line every minute,<br/>kept 30 days")]
    now --> servers[("servers<br/>status, last contact")]
    now --> rules["Rules: OK or<br/>to be checked?"]
    compare -- "CPU of each container" --> snapshots
    rules --> snapshots[("containers<br/>last state only")]
    servers --> overview["Overview and<br/>server page"]
    samples -- "last value" --> overview
    snapshots --> overview
    samples -- "average and maximum<br/>of each interval" --> charts["Charts"]
```

| On the page | How it is computed |
|---|---|
| CPU, of the server and of a container | Difference between two readings |
| Network | Difference between two readings, divided by the seconds between them |
| Memory and disk | From one reading |
| Status of a container | Its state, health check, exit code, and whether Docker keeps restarting it |

So a new server shows memory, disk and containers **within a minute**, CPU and network **a minute later**. There is a
gap, not a zero, also after a restart of the server or of the panel, or when more than 150 seconds passed between two
readings.

The open page asks the panel again every 30 seconds. It never talks to the servers.

## When a reading fails

```mermaid
stateDiagram-v2
    state "Read every minute" as READ {
        state "PENDING<br/>waiting for the first reading" as PENDING
        state "OK" as OK
        state "UNREACHABLE<br/>last values in grey" as UNREACHABLE
        PENDING --> OK: good reading
        PENDING --> UNREACHABLE: 2 failures in a row
        OK --> UNREACHABLE: 2 failures in a row
        UNREACHABLE --> OK: good reading
    }
    state "HOST_KEY_CHANGED<br/>not read any more" as CHANGED
    [*] --> PENDING: you confirm the server
    READ --> CHANGED: another identity
    CHANGED --> PENDING: you confirm the new one
```

- A server that you have not confirmed yet is also `PENDING`, but the panel does not read it.
- One failure alone changes nothing on the page: the next reading comes a minute later.
- Another identity counts at once. It may be a server that you reinstalled, or another machine at that address: the panel
  stops until you compare the fingerprint again.
- If the last good reading is older than 3 minutes, the page shows the server as not read even without two failures.
  That happens when the panel itself was off.
- If only Docker does not answer, the values of the server still arrive, and its containers are shown as unknown.

What to do for each message is in [When something goes wrong](add-server.md#when-something-goes-wrong).

## Where it is in the code

| Step | Files |
|---|---|
| The pages to add a server | `frontend/src/features/add-server/` |
| Add, check, confirm | `ServerController`, `ServerService`, `ConfigLine` in the package `server` |
| What is installed on the server | `server/sidus-setup.sh`: the installer, with `sidus-gate` and `sidus-containers` inside |
| The minute, and the connection | `collector/Collector`, `ssh/SshClient` |
| The format of the answer, and its check | `server/status.schema.json`, `status/StatusParser` |
| Computing and storing | `server/ServerReadings`, `metrics/SampleCalculator`, `container/ContainerRules` |
| What the page asks for | `frontend/src/api/queries.ts` |
