# Changelog

All notable changes to this project. Format: [Keep a Changelog](https://keepachangelog.com/),
versions: [SemVer](https://semver.org/). The section of a version becomes the notes of its release, so it is written for
whoever installs the panel. It says when the installer must be run again on the servers, and when `compose.yaml` changed.

## [Unreleased]

## [0.1.4] - 2026-12-31

`compose.yaml` has not changed, and there is nothing to do on the servers.

### Added

- The version in use is written at the bottom of the pages, after the login.
- An icon for the tab of the browser and the home screen of a phone.

### Fixed

- While the panel asks for the 6-digit code, the back button of the browser returns to the username and password,
  instead of leaving the page.

## [0.1.3] - 2026-12-31

`compose.yaml` has not changed, and there is nothing to do on the servers.

### Changed

- The login asks for the 6-digit code only after the right username and password, and says which of the two steps is
  wrong. So whoever tries passwords now learns when one is right: see [The
  login](https://github.com/sidussoftware/sidus-control/blob/main/docs/security.md#the-login).
- The language is chosen from a menu at the top that shows the current one, instead of a button with the other one.

## [0.1.2] - 2026-12-31

`compose.yaml` has not changed, and there is nothing to do on the servers.

### Changed

- The pages open faster: the browser downloads a third of the data the first time, and keeps it until the next version.
- The charts take less work from the database when there are many servers.

### Fixed

- The activity page shows IPv6 addresses in the usual short form, like `2001:db8::1`. The lines already there keep the
  long one.

## [0.1.1] - 2026-12-30

**Run the installer again on your servers** after the update, as in [Run the installer
again](https://github.com/sidussoftware/sidus-control/blob/main/docs/add-server.md#run-the-installer-again). Until then
the panel shows "The script on this server is old", and the old percentage of the disk. `compose.yaml` has not changed.

### Fixed

- The percentage of the disk is now the one of `df`: the space that Linux reserves for root counts as not available. A
  disk where programs could not write any more was shown at about 95%.
- The installation guide says why the panel can see the visitors who come over IPv6 as one address like `172.18.0.1`,
  and what to do.

## [0.1.0] - 2026-12-30

First stage: servers and containers, read only.

### Added

- Overview of all servers and their containers, with what needs attention first.
- CPU, memory, disk and network of each server, with 30 days of history.
- Adding a server with an installer that you run there: the panel gets no shell and no administrator rights.
- Login with password and 6-digit code, limits on failed attempts, and a list of the activity of the last 30 days.
- Interface in English and Italian.
- Installation with Docker Compose on amd64 and arm64, with guides for
  [installing](https://github.com/sidussoftware/sidus-control/blob/main/docs/install.md),
  [adding servers](https://github.com/sidussoftware/sidus-control/blob/main/docs/add-server.md),
  [backups](https://github.com/sidussoftware/sidus-control/blob/main/docs/backup-restore.md) and
  [personal data](https://github.com/sidussoftware/sidus-control/blob/main/docs/privacy.md).
