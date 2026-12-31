# How the installer works

`sidus-setup.sh` is the script that you run as administrator on every server. This page explains what it does, in which
order, and why, so that you can judge it before you trust it. To use it, follow [Add a server](add-server.md).

It is one readable Bash file, [`server/sidus-setup.sh`](../server/sidus-setup.sh), and this page names its functions so
that you can find them.

- [In short](#in-short)
- [A run, from start to end](#a-run-from-start-to-end)
- [1. The checks](#1-the-checks)
- [2. The configuration line](#2-the-configuration-line)
- [3. The changes](#3-the-changes)
- [The step on SSH](#the-step-on-ssh)
- [What the panel can do afterwards](#what-the-panel-can-do-afterwards)
- [The two installed programs](#the-two-installed-programs)
- [When it stops halfway](#when-it-stops-halfway)
- [Run it again, and remove it](#run-it-again-and-remove-it)
- [Look for yourself](#look-for-yourself)
- [A map of the code](#a-map-of-the-code)
- [How it is tested](#how-it-is-tested)

## In short

- It prepares one user, `sidus`, who can log in only with the key of your panel and run only one program, which answers
  with the state of the server.
- It makes no connection to the network, installs no packages and does not touch the firewall.
- It checks everything first. If something is wrong, it says what and stops before it has changed the server.
- The SSH of the other users stays as it is. The script compares the rules before and after, and undoes its own if they
  differ.
- `sudo sidus-setup --remove` takes everything away, except the apps folder.

| Command | What it does |
|---|---|
| `sudo bash sidus-setup.sh` | Installs, or changes the settings of an earlier installation |
| `sudo bash sidus-setup.sh --yes` | The same, without asking for confirmation |
| `sudo sidus-setup --remove` | Removes it |

It ends with `0` when all is done, `1` when something on the server prevents it, and `2` when the configuration line is
not valid.

## A run, from start to end

```mermaid
flowchart TD
    start(["sudo bash sidus-setup.sh"]) --> checks{"Can this server be prepared?"}
    checks -- no --> nothing["Says what is wrong.<br/>Nothing was changed"]
    checks -- yes --> line["You paste the configuration line"]
    line --> valid{"Every field valid?"}
    valid -- no --> nothing
    valid -- yes --> summary["Shows a summary"]
    summary --> answer{"You type yes?"}
    answer -- no --> nothing
    answer -- yes --> files["Apps folder, sidus-gate, user sidus, /etc/sidus"]
    files --> ssh{"Limits in SSH: do they work, for sidus only?"}
    ssh -- no --> undo["Puts the SSH configuration back"]
    ssh -- yes --> rest["sidus-containers, copy of the installer, settings, sudo rule"]
    rest --> key["Last: the key of the panel"]
    key --> done(["Prints the fingerprint"])
```

The two parts are separate in the file too, under the titles *Checks: none of these changes anything* and *Changes*.

## 1. The checks

`check_requirements` looks at the server before it asks you for anything:

| It checks | Why |
|---|---|
| It runs as root, from a file | It has to create a user, and to copy itself |
| systemd, `sudo`, `visudo`, `curl`, `jq`, `sshd`, `ssh-keygen` | They are used here or by the installed programs. `curl` talks only to Docker, on the same machine |
| OpenSSH 8.2 or newer | Older ones are not supported |
| No user, group or file of somebody else with our names | It never overwrites what it did not create |
| The SSH configuration has no errors already | Reloading it could otherwise lock you out |
| `sshd` reads the folder `sshd_config.d` | The limits for the panel go there |
| Nothing refuses the user `sidus` | The panel could not log in |
| No `/etc/ssh/sshrc` where `/bin/sh` is Bash | `sshd` runs that file before `sidus-gate`, and the two together could let the panel run commands |
| The server has an ed25519 host key | It is the identity that you compare in the panel |

How it recognises its own things: each file contains the words `Installed by sidus-setup`, and the user `sidus` has
`/etc/sidus` as home.

One small exception to "changes nothing": if `/run/sshd` is missing, it creates that empty folder, because `sshd` needs it
even to check its own configuration. It is in memory, and disappears when the server restarts.

## 2. The configuration line

The panel writes a line like this one, and you carry it to the server:

```text
sidus1 key=AAAAC3NzaC1lZDI1NTE5AAAAI… role=apps docker=rootless docker-user=deploy apps-dir=/srv/apps from=192.0.2.10
```

| Field | Values |
|---|---|
| `sidus1` | The version of this format |
| `key` | The public key of the panel, ed25519 only |
| `role` | `apps` or `read-only` |
| `docker` | `root`, `rootless` or `none` |
| `docker-user` | Only with `rootless`: a user that exists, not root and not `sidus` |
| `apps-dir` | Only with the role `apps`: a full path of at least two levels, never in a system folder like `/etc` or `/usr` |
| `from` | Optional: the addresses that the key is accepted from |

**The script does not trust this line**, because somebody could have changed it, or got into your panel. `parse_line`
only compares it and prints it, and never executes any of it. It refuses unknown, repeated and missing fields, control
characters, and text after the line. What matters is accepted from a list of what is good, not refused from a list of
what is bad.

You then see a summary, and nothing happens until you type `yes`.

## 3. The changes

`install_all` works in an order where a stop at any point leaves nothing open:

1. **The apps folder**, only with the role `apps` and if it is missing (`create_apps_dir`). If other users could redirect
   a part of its path, root does not create it: they could make root write somewhere else.
2. **`sidus-gate`**, the only program for the panel. It comes before the user because it is also their shell.
3. **The user `sidus`** (`create_user`): a system user without a password, in no other group. Its number is between 600
   and 699, far from those that the users inside containers usually have.
4. **`/etc/sidus`**, for the settings and the key. It belongs to root: `sidus` cannot write anywhere in it.
5. **The limits in SSH** (`restrict_ssh`), explained [below](#the-step-on-ssh).
6. **`sidus-containers`, a copy of the installer, the settings and the rule for `sudo`.** `visudo` checks the rule before
   it is used. Without Docker there is no rule.
7. **The key of the panel, last.** Only now can the panel log in, and every limit is already there.

Each file is written under a temporary name and then put in place in one step (`put_file`), so nobody ever reads half a
file. The full list of the files is in [What the installer changes](add-server.md#what-the-installer-changes).

## The step on SSH

It is the most delicate one: a mistake could lock you out. Every server has its own SSH configuration, so the script does
not guess what its rules will do. It asks `sshd` itself, with `sshd -T`, which prints the rules that count for a user.

```mermaid
flowchart TD
    before["Note the rules that count for the others"] --> write["Write 20-sidus.conf"]
    write --> limited{"Does sshd already limit who can log in?"}
    limited -- "yes, AllowUsers or AllowGroups" --> allow["Add sidus to them"]
    limited -- no --> check
    allow --> check{"No errors, all our rules count for sidus, and the others are as before?"}
    check -- yes --> load["sshd reads its files again.<br/>Open sessions stay open"]
    load --> runs{"Still running?"}
    runs -- yes --> ok(["Go on"])
    check -- no --> undo["Put the old files back, say why, and stop"]
    runs -- no --> undo
```

This is the file that it writes, `/etc/ssh/sshd_config.d/20-sidus.conf`:

```text
Match User sidus
ForceCommand /usr/local/bin/sidus-gate
PermitTTY no
DisableForwarding yes
PermitTunnel no
PubkeyAuthentication yes
AuthenticationMethods publickey
AuthorizedKeysFile /etc/sidus/.ssh/authorized_keys
AcceptEnv LANG
```

- Everything is inside `Match User sidus`: it cannot count for anybody else.
- Whatever the panel asks for, `sshd` runs `sidus-gate`. No terminal, no tunnels, no forwarding, no password.
- `AllowUsers sidus` is added only where such a limit is already there. Where there is none, adding it would lock
  everybody else out.
- "The others" are checked with the user `root`, for a login that comes from the machine itself. A rule of yours that
  counts only for one user or one address is not looked at. That is why the guide tells you to keep a second session
  open.

## What the panel can do afterwards

Several limits stand one behind the other. If one were missing, the next would still hold.

```mermaid
flowchart LR
    panel["Panel"] --> key{"Its key, from an<br/>accepted address?"}
    key -- no --> refused["Refused"]
    key -- yes --> forced["sshd starts sidus-gate,<br/>whatever was asked"]
    forced --> word{"Exactly the word<br/>status?"}
    word -- no --> refused
    word -- yes --> state["Reads CPU, memory,<br/>disk, network"]
    word -- yes --> sudo["sudo: one program only,<br/>without arguments"]
    sudo --> containers["sidus-containers:<br/>a fixed list of fields"]
    state --> answer["One JSON answer"]
    containers --> answer
```

The key has its own limits too, in `/etc/sidus/.ssh/authorized_keys`. They hold even if somebody deletes the SSH file
above:

```text
restrict,command="/usr/local/bin/sidus-gate",from="192.0.2.10" ssh-ed25519 AAAAC3… sidus-control
```

And this is all that `sidus` may do through `sudo`. The two quotes at the end mean "without arguments":

```text
sidus ALL=(deploy) NOPASSWD: /usr/local/bin/sidus-containers ""
```

With normal Docker there is `root` in place of `deploy`. **It is the one thing that runs with high rights**, because
whoever can talk to Docker can do anything on the machine. For this reason `sidus` does not get access to Docker, only to
a program that asks it fixed questions.

## The two installed programs

Both are inside the installer, in `gate_script` and `containers_script`. They belong to root, and the panel cannot change
them: only you can, by running the installer again.

**`sidus-gate`** runs as `sidus`, without rights.

1. It chooses its own `PATH` and language, and ignores what the panel may have put in the environment.
2. It compares the request with the word `status`. Anything else gets an error and nothing more.
3. It reads the CPU and the uptime from `/proc`, then asks `sidus-containers`, then reads memory, disk (`df /`) and
   network. It waits at most 14 seconds for the containers.
4. It prints one JSON answer, in the format of [`status.schema.json`](../server/status.schema.json).

**`sidus-containers`** runs as the user of Docker.

1. It refuses any argument.
2. It asks Docker for the list of the containers, then for the details of all of them at the same time, on the socket of
   the machine. It only asks: it has no way to start, stop or change one.
3. It keeps only these fields: id, name, Compose project and service, image, state, health, exit code, restart policy and
   count, start time, CPU and memory. **Environment variables, where the passwords are, are not among them.** If a field
   has an unexpected form, the whole list is dropped.
4. It has 12 seconds. If Docker does not answer or something fails, it says `DOCKER_UNREACHABLE` and never gives a list
   with holes. Error messages are dropped, because they could quote what Docker said.
5. While it works, it writes the chosen fields, and only those, in a temporary folder that it deletes at the end.

## When it stops halfway

An error, `Ctrl-C` or a lost connection all go through `on_exit`:

- **Before you type `yes`** nothing was changed.
- **During the changes** the SSH configuration goes back to how it was, and `sshd` reads it again if it had to. The other
  files can stay, but they open nothing: the key comes last. The script tells you to solve the problem and run it again,
  or to undo it with `--remove`.
- **If the file was downloaded only in part**, nothing at all happens: the line that starts everything is the last one.

## Run it again, and remove it

Running it again is safe: every step replaces what is there with the same thing, or with the new settings.

`--remove` (`remove_all`) goes in the opposite order, so that the key never opens a door without its limits:

1. the key of the panel;
2. the processes and the user `sidus`;
3. the two programs, the copy of the installer, the rule for `sudo` and `/etc/sidus`;
4. the limits in SSH, last.

It removes only what it recognises as its own, and tells you where the apps folder is, which it does not touch.

## Look for yourself

On a server where it is installed. This prints the settings, the key with its limits, and the rules:

```bash
sudo tail -n +1 /etc/sidus/config /etc/sidus/.ssh/authorized_keys /etc/ssh/sshd_config.d/20-sidus.conf
sudo -l -U sidus
```

This prints **exactly what the panel receives**, every field of it:

```bash
sudo -u sidus SSH_ORIGINAL_COMMAND=status /usr/local/bin/sidus-gate | jq
```

And this is what happens with any other request. It answers `sidus-gate: the only accepted command is "status"`:

```bash
sudo -u sidus SSH_ORIGINAL_COMMAND=id /usr/local/bin/sidus-gate
```

The programs are text files that you can read: `/usr/local/bin/sidus-gate`, `/usr/local/bin/sidus-containers`, and
`/usr/local/sbin/sidus-setup`, which is the installer as you ran it.

## A map of the code

| Part of the file | Functions |
|---|---|
| Start and end | `main`, `on_exit`, `die` |
| The installed programs | `gate_script`; `containers_script`, with `collect`, `read_container` and `docker_get` inside |
| Checks on the server | `check_requirements`, `check_ssh`, `effective_ssh_rules`, `check_not_denied`, `explain_include` |
| What is ours and what is not | `is_our_file`, `is_our_user`, `is_our_config_dir`, `refuse_other_path`, `refuse_other_sidus_user` |
| The configuration line | `read_line`, `parse_line`, `refuse_line`, `show_summary`, `confirm` |
| The apps folder | `check_apps_dir`, `is_system_folder`, `only_root_can_change`, `ask_for_apps_dir`, `create_apps_dir` |
| Docker | `warn_if_docker_is_missing` |
| Changes | `install_all`, `put_file`, `create_user` |
| SSH | `ssh_rules`, `restrict_ssh`, `check_effective_rules`, `load_ssh`, `undo_ssh` |
| Removal | `remove_all`, `stop_sidus_processes` |

`SCRIPT_VERSION`, at the top, is the number that the panel compares with its own to say "The script on this server is
old".

## How it is tested

Every change is tested on Debian 12 and 13, Ubuntu 22.04 and 24.04, in containers with a real systemd and a real `sshd`,
and then against a real Docker, normal and rootless. The cases are in [`server/test/cases`](../server/test/cases):

| Cases | What they try |
|---|---|
| `10` | Wrong configuration lines: each is refused, and the server stays untouched |
| `11` | Missing requirements, and users or files of somebody else with our names |
| `12` | Who owns each file, and what `sidus` can do |
| `13`, `14` | Running it again, also after an interruption, and removing it |
| `15` | A user who tries to make root create folders elsewhere |
| `20`, `21`, `22` | Servers with different or broken SSH settings: the others still log in as before |
| `30`, `31` | The answer, compared with its format |
| `32` | Passwords in the containers: none of them reaches the panel |

To run them you need Docker:

```bash
server/test/run.sh ubuntu:24.04
```
