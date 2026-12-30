# Personal data

This is what a Sidus Control panel stores about people, so that whoever runs one can describe it in their own records.
The panel is yours: the data stays on your machine. Sidus Software receives nothing, and there are no usage statistics.

| Data | Why | How long |
|---|---|---|
| Username, password (only as a bcrypt hash), secret of the authenticator app (encrypted), language | To log in | Until you [delete the account](install.md#change-the-password-or-lost-phone-or-password) |
| Username in an open session, and two cookies in the browser (`SESSION`, `XSRF-TOKEN`) | To stay logged in and protect the forms | The session ends 12 hours after the last activity, or when you log out |
| IP address, date and time of each successful or failed login, of the creation of the account, and of each server added, changed, removed or whose identity was confirmed | To notice who tries to get in | 30 days; a cleanup runs every night |
| IP address of each login or first access attempt, in memory | To block an address for 15 minutes after 5 failures | Until the first nightly cleanup at least 15 minutes after the attempt: at most 24 hours and 15 minutes. A restart of the panel deletes them all |

What someone types as username or password in a failed login is not stored.

The names, addresses and containers of your servers are not personal data by themselves, but names can contain some: a
host name, or a container named after a customer.

## Copies outside the database

- **Backups** hold the first and the third line of the table. They live as long as you keep them: the example in [Back
  up](backup-restore.md#back-up) deletes them after 30 days, so an IP address can be in a backup for about 60 days after
  the login.
- **The log of the panel** has no usernames and no visitors' addresses. It can hold addresses of your servers. Docker
  keeps at most 30 MB of it, however old it is.
- **Your proxy** probably writes the address of every visitor in its own log. That is up to its settings.
- **On each server,** the SSH log shows the address of the panel at every reading.

## Delete it earlier

To delete all the recorded activity, in the folder of the panel:

```bash
docker compose exec -T db psql -U sidus -c "DELETE FROM activities;"
```
