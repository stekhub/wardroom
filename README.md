<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/logo/wardroom-header-dark.svg">
    <img src="assets/logo/wardroom-header-light.svg" alt="Wardroom" width="624">
  </picture>
  <h1 align="center">Newsgroups deserve a modern home.</h1>
</div>

## What is Wardroom?

Wardroom is a free, open-source newsreader for text newsgroups. It runs self-hosted, as one Docker container that you open in your browser, or as an app on Windows 11 in a window of its own. Threads are shown as conversations, and the articles you read are stored locally.

Wardroom works with any server that speaks NNTP, the newsgroup protocol. That can be a Usenet provider, or a standalone news server run by a project, a company or yourself. It does not download binaries or attachments.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/thread-dark.webp">
    <img src="docs/images/thread-light.webp" width="800" alt="A discussion in Wardroom, shown as a conversation">
  </picture>
</p>

### Jump to a date

Newsgroups hold decades of discussions. Pick any day, and Wardroom shows the group as it was then. It finds the right place on the server in seconds, without downloading everything in between.

### Sort groups by activity

A server can offer tens of thousands of groups, and many of them went quiet long ago. Wardroom shows how many articles each group gets per day and can sort the list by it, so you see where people still talk.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/discover-dark.webp">
    <img src="docs/images/discover-light.webp" width="800" alt="The discover view: the groups of the server, sorted by activity">
  </picture>
</p>

### Other features

- **Threads:** articles are grouped into threads and shown as a conversation.
- **Subscriptions:** search the groups of your server, subscribe to them and see unread counts.
- **Posting:** start discussions and reply, in one group or in several.
- **Search:** full-text search in the stored articles, in one group or in all.
- **Classic view:** a compact list of subjects with a reading pane, beside the list or below it.
- **Ignoring:** hide authors, threads, groups and words in subjects.
- **Local cache:** synchronized articles are stored locally, with a size limit.
- **Light and dark theme, phone and keyboard:** Wardroom follows the theme of your system, fits a narrow screen and has keyboard shortcuts.
- **Two-factor authentication:** protect the login with a code from an authenticator app.
- **Simple to run:** one container, one data directory, one owner account, one news server.

## Quick install

You need Docker with Docker Compose and access to an NNTP server. The image runs on amd64 and arm64, for example on a Raspberry Pi 3, 4 or 5 with a 64-bit operating system.

1. Create a directory for Wardroom and save this file in it as `compose.yaml`:

   ```yaml
   services:
     wardroom:
       image: ghcr.io/stekhub/wardroom:latest
       restart: unless-stopped
       ports:
         - "8119:8119"
       environment:
         - PUID=1000
         - PGID=1000
         - TZ=Etc/UTC
       volumes:
         - ./config:/config
   ```

2. Start Wardroom:

   ```bash
   docker compose up -d
   ```

3. Open `http://localhost:8119` in your browser.

On the first start, a wizard asks for two things: a username and password for your Wardroom account, and the connection details of your NNTP server. After that, Wardroom shows the groups your server offers.

### Settings in the Compose file

| Setting | Meaning |
|---|---|
| `PUID`, `PGID` | User and group ID that Wardroom runs as. Files in `config` belong to this user. |
| `TZ` | Time zone of the container, for example `Europe/Vienna`. |
| `ports` | Wardroom listens on port 8119. To use another port on the host, change the left number, for example `"9000:8119"`. |
| `./config:/config` | The data directory. It holds the database, the encryption key and automatic backups. |

## Install on Windows

On Windows 11, Wardroom also runs as an app, without Docker. It opens in a window of its own and keeps your groups up to date from the notification area.

```
winget install stekhub.Wardroom
```

The short form `winget install wardroom` also works.

Or download `Wardroom-….msi` from the [latest release](https://github.com/stekhub/wardroom/releases/latest) and open it. The installer needs no administrator rights. Then open Wardroom from the Start menu; the same wizard asks for your account and your NNTP server.

The user guide has more: [Wardroom on Windows](docs/user-guide.md#wardroom-on-windows).

## Documentation

The [user guide](docs/user-guide.md) covers everything beyond the quick install:

- [Wardroom on Windows](docs/user-guide.md#wardroom-on-windows): installing, updating, where the data is
- [Backups and updates](docs/user-guide.md#backups-and-updates)
- [Troubleshooting](docs/user-guide.md#troubleshooting): forgotten password, lost key file, more detail in the log
- [Advanced: keeping the encryption key outside the data directory](docs/user-guide.md#advanced-keeping-the-encryption-key-outside-the-data-directory)
- [Building from source](docs/user-guide.md#building-from-source)

For people who want to work on Wardroom:

- [Contribution guidelines](CONTRIBUTING.md): how to report problems and send changes.
- [AI guidelines](docs/ai-guidelines.md): Wardroom is built with the help of an AI coding assistant. This document explains how, and which rules keep humans in control.
