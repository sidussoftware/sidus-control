# Security

A panel that is connected to all your servers must answer one question first: **what happens if somebody gets into it?**
This page answers it, explains how the login and the connections are protected, and says plainly what is not.

To report a problem, see [SECURITY.md](../SECURITY.md).

- [In short](#in-short)
- [Who trusts whom](#who-trusts-whom)
- [What if…](#what-if)
- [The login](#the-login)
- [The session and the pages](#the-session-and-the-pages)
- [The connection to the servers](#the-connection-to-the-servers)
- [Where the secrets are](#where-the-secrets-are)
- [What it does not protect from](#what-it-does-not-protect-from)
- [If you suspect something](#if-you-suspect-something)
- [What is up to you](#what-is-up-to-you)
- [Where it is in the code](#where-it-is-in-the-code)

## In short

- **The panel can only read.** On your servers its key opens one program, which accepts one word and answers with the
  state of the server. No commands, no files, no shell. The limit is on each server, not in the panel: whoever takes the
  panel does not take the servers.
- The login needs a password and a 6-digit code, and blocks whoever keeps trying.
- The panel does not get the passwords of your containers: they are dropped on the server, before the answer leaves.
- It sends nothing to us or to anybody else, and does not update itself.

## Who trusts whom

An arrow goes from the one who connects. On each one is what the other side asks for before it answers.

```mermaid
flowchart LR
    internet(["Internet"]) -- "HTTPS" --> proxy["Your HTTPS proxy"]
    subgraph machine["Machine of the panel"]
        panel["Panel"]
        db[("PostgreSQL")]
        key["Private SSH key"]
        panel -- "password" --> db
        panel --- key
    end
    proxy -- "username, password,<br/>6-digit code" --> panel
    subgraph server["Each server"]
        ssh["SSH server"] --> gate["sidus-gate:<br/>only status"]
    end
    panel -- "its key; and the server<br/>must be the confirmed one" --> ssh
```

Nobody trusts more than needed:

- **The servers do not trust the panel.** They limit it by themselves, with rules that only you can change as
  administrator.
- **The panel does not trust the servers.** It checks every field of their answers and refuses what is too long, of the
  wrong type or out of range. They have no access to it.
- **You should not trust the panel blindly either.** The guide tells you to take the commands to run as administrator
  from GitHub and never from a page of the panel, so that somebody inside it cannot give you other ones.

## What if…

| Somebody has… | They can | They cannot |
|---|---|---|
| **Your open session, or the login with its code** | See servers, containers, history and activity. Add, change and remove servers in the panel; try from the machine of the panel which addresses answer to SSH | Run anything on the servers. Read the SSH key or the secrets: no page and no API shows them. Change your password |
| **Your password only** | Try codes: 5, then all logins are blocked for 15 minutes, yours too, and *Activity* shows it. If they go on like this, they have about 1 chance in 700 for each day | Get in, except by that luck: so change the password as soon as you see it |
| **The SSH key of the panel** | Read the state of every server that accepts it, until you replace it. With [`PANEL_ADDRESSES`](add-server.md#accept-the-panel-only-from-its-address), only from those addresses | Get a shell, copy files, open tunnels, use `sudo` for anything else |
| **A backup of the database** | Read names and addresses of the servers, containers, history, and activity with the addresses you logged in from. Try to guess the password from its hash | Log in: the secret of the codes is encrypted, and the open sessions are not in the backup of our guide |
| **The `.env`** | Decrypt the secret of the codes, *if* they also have the database, and then they still need the password | Reach the database from outside: it has no open port |
| **The machine of the panel, as administrator** | All of the above. Also show you false data, and read your password while you type it | Get into the other servers through the panel: its key still only reads |
| **One of your servers, as administrator** (not the one where the panel runs) | Send false data about that server. See the address and the public key of the panel | See the other servers, or get into the panel |

If the machine of the panel does other work too, whoever controls it has that as well. That has nothing to do with the
panel, but it is a reason to choose that machine with care.

## The login

There is one account. Nobody can create a second one: the database itself refuses it.

**The first access** asks for a setup code, 32 random characters that the panel writes in its log only while there is no
account. So only whoever can read the log on that machine can create the account, and not the first stranger who finds
the page.

After that, each login goes this way:

```mermaid
flowchart TD
    start(["Username and password"]) --> first{"Both right?"}
    first -- no --> refused["Refused, without saying<br/>which one is wrong"]
    first -- yes --> code(["Asks for the 6-digit code"])
    code --> right{"All three right, and<br/>the code never used?"}
    right -- yes --> in(["In, with a new session"])
    right -- no --> wrong["Refused: asks for<br/>the code again"]
    wrong --> fifth{"5th wrong code in a row<br/>with the right password?"}
    fifth -- yes --> block["All logins blocked<br/>for 15 minutes"]
```

Before each of the two steps, the panel refuses whoever is blocked: everybody after 5 wrong codes, or only one address
after 5 failures in 15 minutes.

- **The password** has at least 12 characters. Only its bcrypt hash is stored, never the password.
- **The code** is the usual one of authenticator apps (TOTP). It is valid for its 30 seconds and the 30 before and
  after, and only once: somebody who sees you type it cannot use it again.
- **The first step opens nothing.** The session starts only at the second one, which checks all three again.
- **Whoever tries passwords learns when one is right,** because the panel then asks for the code. It is the price of
  saying clearly what is wrong. Between a wrong username and a wrong password it makes no difference, not even in the
  time it takes. A right password without a code after it leaves no line in *Activity*.
- **Two different blocks.** The one by address stops whoever guesses from one place. The one for everybody starts only
  when somebody has the right password, and stops them from trying all the codes from many places. For IPv6 an address
  means its whole `/64` network, because one person has that many.
- Every login, good or failed, is in *Activity* with its address. What was typed is never stored or logged.

## The session and the pages

- The session ends 12 hours after the last thing you did. A page left open does not keep it alive. *Log out* ends it on
  the server too, not only in the browser.
- Its cookie cannot be read by scripts and travels only over HTTPS. Another site can open the panel with a link, but
  cannot send it other requests in your name (`HttpOnly`, `Secure`, `SameSite=Lax`). It changes at every login.
- Every change also needs a second token (CSRF), which another site cannot read.
- The browser gets the order to run only the scripts of the panel, not to show it inside other pages, and to come back
  only with HTTPS (`Content-Security-Policy`, `X-Frame-Options`, `Strict-Transport-Security`).
- Without a login the panel answers only: is it working, does the account exist, the login and the first access. The
  files of the interface are open too, and hold no data.
- Requests are limited to 64 KB, and there are no uploads.

## The connection to the servers

- **The server recognises the panel** by an ed25519 key, made by the panel at its first start. There is no password.
- **The panel recognises the server** by the fingerprint that you compared and confirmed. If another machine answers at
  that address, the panel sends nothing more and stops reading it until you confirm again.
- **What the key can do** is decided on the server, by several limits one behind the other. They are explained in [How
  the installer works](installer.md#what-the-panel-can-do-afterwards).
- The panel runs `ssh` directly, never through a shell, so a name or an address cannot become a command. That program
  does not receive the secrets of the panel, and is stopped after 20 seconds or 1 MB of answer.

## Where the secrets are

| Secret | Where | Protected by |
|---|---|---|
| Your password | Database | Only as a bcrypt hash |
| Secret of the 6-digit codes | Database | Encrypted (AES-256-GCM) with `APP_ENCRYPTION_KEY` |
| `APP_ENCRYPTION_KEY`, password of the database | `.env` | The rights of the file: `chmod 600` in the guide. Whoever can use Docker on that machine can read them too |
| Open sessions | Database | Same as above. Left out of the backup in our guide |
| Private SSH key | Docker volume `sidus-control_ssh-key` | Only the user of the panel, in its container, and the administrator of the machine can read it. **It has no passphrase**: the panel must be able to use it alone at night |
| Setup code | Log and memory | Useless once the account exists |

In the container the panel does not run as root, and it has no access to Docker. The database has no open port. The
panel listens on `127.0.0.1` only, unless you change it.

## What it does not protect from

We prefer to say it here than to let you find out:

- **A false copy of the login page.** If you type password and code there, whoever made it can use them within a minute.
  Look at the address before you type.
- **Whoever is administrator of the panel's machine, or of your HTTPS proxy.** They see everything that passes there, the
  password too.
- **Somebody who knows your password can keep you out,** by blocking the logins every 15 minutes. You [change
  it](install.md#change-the-password-or-lost-phone-or-password) from the machine of the panel.
- **It does not warn you.** A strange login is in *Activity*, but nobody tells you: you have to look. Alerts are a later
  stage.
- **There are no** recovery codes, no page to change the password and no list of the open sessions. All three are
  solved from the machine of the panel, as below.
- **The database is not encrypted,** apart from the secret of the codes. If that matters to you, encrypt the disk.
- **The block by address is in memory:** a restart of the panel forgets it. The one for everybody is in the database,
  and stays.
- **The files of a release are not signed.** The checksum of the installer shows that it arrived complete, not who made
  it. You trust GitHub and this repository.
- **Nobody independent has audited this code.** It is young. It is also open and small enough to read: tell us what you
  find.

## If you suspect something

In the folder of the panel.

**Somebody could be inside, or knows the password.** [Delete the account and do the first access
again](install.md#change-the-password-or-lost-phone-or-password): this also ends every open session. Then look in
*Activity* and at the list of the servers.

**You left a session open somewhere.** This ends all of them, and changes nothing else:

```bash
docker compose exec -T db psql -U sidus -c "DELETE FROM spring_session;"
```

**The SSH key could have been copied.** This makes a new one:

```bash
docker compose rm -sf app && docker volume rm sidus-control_ssh-key && docker compose up -d --wait
```

The old key keeps working on each server until you [run the installer again](add-server.md#run-the-installer-again)
there with a new line. To close a server at once, run `sudo sidus-setup --remove` on it.

**Somebody was administrator on the machine of the panel.** Do not clean it: install the panel on another machine, with
a new `.env`; it makes a new key by itself. The servers and their history come back with a [backup made
before](backup-restore.md#move-to-a-new-machine). Then delete the account that came with it, as above, and let the new
key into each server. If you used that
password somewhere else, change it there too.

## What is up to you

1. Put the panel behind HTTPS, and never open its port to the internet: the
   [rules for the proxy](install.md#3-put-https-in-front-of-it) also say how it must pass the visitor's address.
2. Use a long password that you use nowhere else.
3. Keep `.env` apart from the backups.
4. If the panel has a fixed address, [accept its key only from there](add-server.md#accept-the-panel-only-from-its-address).
5. Install the new versions: only the latest one gets security fixes.
6. Look at *Activity* now and then.

If you use the panel only from home or through a VPN, you can also make the proxy accept only those addresses. The panel
does not need to be on the internet.

## Where it is in the code

The Java classes are in `backend/src/main/java/io/github/sidussoftware/siduscontrol/`, and their tests in the same
packages under `backend/src/test/`.

| What | Where | Tested in |
|---|---|---|
| Login, first access, the block for everybody | `account/AccountService`, `AccountRepository`, `SetupCode` | `AuthIT` |
| The block by address | `account/LoginThrottle` | `LoginThrottleTest` |
| The 6-digit codes, and their encryption | `account/Totp`, `SecretCipher` | `TotpTest`, `SecretCipherTest` |
| The end of a session | `account/IdleSessionFilter` | `IdleSessionIT` |
| What is open without a login, headers, CSRF | `config/SecurityConfig`, `resources/application.yml` | `SecurityIT` |
| The connection to the servers | `ssh/SshClient`, `PanelKey`, `LimitedProcess` | `SshClientIT` |
| The checks on the answers | `status/StatusParser` | `StatusParserTest` |
| The limits on the servers | `server/sidus-setup.sh` | `server/test/` |

Every week Dependabot looks for new versions of the libraries. The automatic checks use fixed versions of the GitHub
actions, and every change to the code runs all these tests.
