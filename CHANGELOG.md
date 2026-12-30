# Changelog

All notable changes to this project. Format: [Keep a Changelog](https://keepachangelog.com/),
versions: [SemVer](https://semver.org/). The section of a version becomes the notes of its release, so it is written for
whoever installs the panel. It says when the installer must be run again on the servers, and when `compose.yaml` changed.

## [Unreleased]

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
