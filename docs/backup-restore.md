# Back up and restore the panel

All the commands run in the folder of the panel, the one with `compose.yaml` and `.env`.

- [What to keep](#what-to-keep)
- [Back up](#back-up)
- [Restore](#restore)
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
mkdir -p backups
chmod 700 backups
docker compose exec -T db pg_dump -U sidus -Fc --exclude-table-data='spring_session*' sidus > "backups/sidus-$(date +%F).dump"
```

The open logins (`spring_session`) are left out: somebody who finds the backup could use them to get in.

Check that the file can be read. This prints a list of what is in it:

```bash
docker compose exec -T db pg_restore --list < "backups/sidus-$(date +%F).dump"
```

**Copy the file to another machine.** A backup on the same disk is lost together with the panel.

To do it every night, open the list of scheduled commands with `crontab -e` and add this, on one line. It also deletes
the backups older than 30 days:

```
15 3 * * * cd ~/sidus-control && docker compose exec -T db pg_dump -U sidus -Fc --exclude-table-data='spring_session*' sidus > "backups/sidus-$(date +\%F).dump" && find backups -name '*.dump' -mtime +30 -delete
```

## Restore

This replaces everything in the panel with what is in the backup.

**On a new machine:** first follow [steps 1 and 3 of the installation](install.md#1-download-and-fill-in-the-settings),
with the same version that made the backup or a newer one. Use your old `.env` instead of making new secrets, and do not
start the panel yet. Copy the backup into the folder `backups`.

Choose the file:

```bash
export backup=backups/sidus-2026-12-30.dump
```

Then, in the same terminal:

<!-- test: restore -->
```bash
docker compose up -d --wait db
docker compose stop app
docker compose exec -T db dropdb -U sidus --force --if-exists sidus
docker compose exec -T db createdb -U sidus sidus
docker compose exec -T db pg_restore -U sidus -d sidus --exit-on-error < "$backup"
docker compose up -d --wait
```

Log in with the username, password and authenticator app of the time of the backup. On a new machine, you now have to
[let the panel into the servers again](#the-ssh-key).

Try a restore once, before you need it.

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

You can still use the backup. Make a new `.env` as in the [installation](install.md#1-download-and-fill-in-the-settings)
and restore. The panel can no longer read the secret of your authenticator app, so [delete the account and do the first
access again](install.md#change-the-password-or-lost-phone-or-password). The servers and their history stay.

If only the `.env` is gone but the database is still in its Docker volume, make a backup first: that does not need the
lost password. Then `docker compose down -v` deletes the old database **and the SSH key**, and you go on as on a new
machine.
