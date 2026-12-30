# Back up and restore the panel

All the commands run in the folder of the panel, the one with `compose.yaml` and `.env`.

- [What to keep](#what-to-keep)
- [Back up](#back-up)
- [Restore](#restore)
- [Move to a new machine](#move-to-a-new-machine)
- [The SSH key](#the-ssh-key)
- [If you lost the .env](#if-you-lost-the-env)

## What to keep

| What | What it holds | How often |
|---|---|---|
| The database | Account, servers, 30 days of history, activity | Every day |
| `.env` (and `compose.override.yaml`, if you have one) | Settings, the password of the database, and the key that protects the second factor of the login | Once, and after you change it |

**Keep `.env` apart from the backups of the database,** for example in your password manager. In the database, the
secret that makes the 6-digit codes is encrypted with `APP_ENCRYPTION_KEY`, which is in `.env`: whoever finds only one
of the two cannot make the codes.

The SSH key of the panel is left out on purpose: [see below](#the-ssh-key).

## Back up

The panel can keep running.

<!-- test: backup -->
```bash
mkdir -p backups && chmod 700 backups &&
  docker compose exec -T db pg_dump -U sidus -Fc --exclude-table-data='spring_session*' sidus > backups/unfinished &&
  docker compose exec -T db pg_restore --list < backups/unfinished > /dev/null &&
  mv backups/unfinished "backups/sidus-$(date +%F).dump" && ls -l backups
```

At the end it lists your backups: **if that list does not appear, the backup failed,** for the reason shown above it. An
earlier backup is replaced only by a new one that is complete and can be read.

The open logins (`spring_session`) are left out: somebody who finds the backup could use them to get in.

**Copy the file to another machine.** A backup on the same disk is lost together with the panel.

To do it every night, open the list of scheduled commands with `crontab -e` and add this, on one line. It also deletes
the backups older than 30 days:

```
15 3 * * * cd ~/sidus-control && docker compose exec -T db pg_dump -U sidus -Fc --exclude-table-data='spring_session*' sidus > backups/unfinished && mv backups/unfinished "backups/sidus-$(date +\%F).dump" && find backups -name '*.dump' -mtime +30 -delete
```

## Restore

This replaces everything in the panel with what is in the backup. On a new machine, first follow [Move to a new
machine](#move-to-a-new-machine).

Choose the file. The second command shows it, with its date and size:

```bash
export backup=backups/sidus-2026-12-30.dump
ls -l "$backup"
```

Then, in the same terminal, paste all of this:

<!-- test: restore -->
```bash
docker compose up -d --wait db &&
  docker compose exec -T db dropdb -U sidus --if-exists sidus_new &&
  docker compose exec -T db createdb -U sidus sidus_new &&
  docker compose exec -T db pg_restore -U sidus -d sidus_new --exit-on-error < "$backup" &&
  { docker compose exec -T db psql -U sidus -d sidus_new -At -c "SELECT script FROM flyway_schema_history" |
    grep -qx V2026_12_30_1000__create_accounts.sql ||
    { echo "Stopped: this is not a backup of Sidus Control"; false; }; } &&
  docker compose stop app &&
  docker compose exec -T db psql -U sidus -d postgres -v ON_ERROR_STOP=1 \
    -c "DROP DATABASE IF EXISTS sidus WITH (FORCE)" -c "ALTER DATABASE sidus_new RENAME TO sidus" &&
  docker compose up -d --wait && echo "Restored: $backup"
```

It first restores into a new database, and puts that in place of the old one only if the whole backup was read and it is
one of this panel. If the last line is not `Restored: …`, look at the error above it. With a file that is missing,
damaged or of another program, nothing has changed and the panel is still running.

Log in with the username, password and authenticator app of the time of the backup.

Try a restore once, before you need it.

## Move to a new machine

1. Follow [step 1 of the installation](install.md#1-download-and-fill-in-the-settings), with the version that made the
   backup or a newer one. Use your old `.env` in place of the new one, and copy `compose.override.yaml` too if you have
   one. Do not start the panel yet.
2. Two settings in `.env` can belong to the old machine: `BIND_ADDRESS`, if it is not `127.0.0.1`, and
   `PANEL_ADDRESSES`, if it is not empty. Write the [addresses of the new
   one](add-server.md#accept-the-panel-only-from-its-address): with the old ones, Docker cannot start the panel, or the
   servers refuse it.
3. If `compose.override.yaml` names the network of a proxy that runs in Docker, install and start that proxy here before
   you go on, and check that [its network](install.md#nginx-proxy-manager-in-docker-on-the-same-machine) still has the
   same name. Without it the restore stops with `network … declared as external, but could not be found`.
4. Copy the backup into the folder `backups` and [restore it](#restore). This also starts the panel.
5. [Put HTTPS in front of it](install.md#3-put-https-in-front-of-it).
6. [Let the panel into the servers again](#the-ssh-key): it has a new key.

## The SSH key

The panel logs in on the servers with a key that it makes at its first start. The key is in the Docker volume
`sidus-control_ssh-key`. It survives updates, `docker compose down` and a restore on the same machine.

We advise you not to copy it anywhere: it opens the same door on all your servers, and it is easy to replace. If it is
lost, as when you move to another machine, the panel makes a new one by itself. The servers then refuse it ("The server
answers but does not let the panel in"), until you do this for each of them:

1. in the panel open the server, then *Edit*, then *New configuration line*, and create the line;
2. [run the installer again](add-server.md#run-the-installer-again) on the server and paste the line. The old key stops
   working there.

The history stays, with a gap for the time in between.

## If you lost the .env

First make a new `.env` as in [step 1 of the installation](install.md#1-download-and-fill-in-the-settings), with the
version that you were using. Do not start the panel yet.

**If the machine of the panel is lost too,** go on with [Move to a new machine](#move-to-a-new-machine), with the new
`.env` in place of the old one.

**If the database is still in its Docker volume,** you lose nothing. Start only the database:

<!-- test: lost-env-database -->
```bash
docker compose up -d --wait db
```

[Make a backup](#back-up) now: it does not need the lost password. Go on only if the list of the backups appears. Then
give the database the new password of the new `.env`, and start the panel:

<!-- test: lost-env-password -->
```bash
echo "ALTER USER sidus PASSWORD '$(sed -n 's/^POSTGRES_PASSWORD=//p' .env)';" |
  docker compose exec -T db psql -U sidus -v ON_ERROR_STOP=1 &&
  docker compose up -d --wait
```

In both cases the panel can no longer read the secret of your authenticator app, because `APP_ENCRYPTION_KEY` is new
too: [delete the account and do the first access again](install.md#change-the-password-or-lost-phone-or-password). The
servers and their history stay.
