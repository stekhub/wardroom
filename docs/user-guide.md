# Wardroom user guide

This guide covers running Wardroom after the installation. For the installation itself, see the [quick install](../README.md#quick-install) in the README. Most sections describe Wardroom in a container; what is different in the Windows app is in [Wardroom on Windows](#wardroom-on-windows).

- [Light and dark theme](#light-and-dark-theme)
- [Reading with the keyboard](#reading-with-the-keyboard)
- [Login and security](#login-and-security)
- [Wardroom on Windows](#wardroom-on-windows)
- [Backups and updates](#backups-and-updates)
- [Troubleshooting](#troubleshooting)
- [The newest articles](#the-newest-articles), [Classic view](#classic-view), [Finding groups](#finding-groups), [Searching](#searching), [Posting to several groups](#posting-to-several-groups), [Ignoring](#ignoring), [On a phone and with a screen reader](#on-a-phone-and-with-a-screen-reader), [Wardroom as an app on a phone](#wardroom-as-an-app-on-a-phone)
- [Advanced: keeping the encryption key outside the data directory](#advanced-keeping-the-encryption-key-outside-the-data-directory)
- [Building from source](#building-from-source)

## Light and dark theme

Wardroom has a light and a dark theme. Choose one in the settings, section "Preferences":

- **Light** or **Dark** keeps that theme.
- **System**, the default, follows the light or dark setting of your device and changes with it.

The choice is stored in the browser, so your phone can use another theme than your computer. A browser that does not keep site data uses System after every reload.

## Reading with the keyboard

In a group and in a discussion, single keys help you read without the mouse:

| Key | What it does |
|---|---|
| `N` | Opens the next unread article. At the end of a group, it opens the next group with unread articles. |
| `Space` | Scrolls down. At the end of the page, it does what `N` does. |
| `J` and `K` | Go to the next and the previous article. In a group, they move between the discussions; Enter opens one. |
| `R` | Replies to the current article. |
| `C` | Marks the discussion as read and goes on as `N`. |
| `?` | Shows the list of keys. |

An article that a key reaches is marked as read. The keys do nothing while you type in a field.

To read an article again later, choose "Mark as unread" in its menu. It stays unread until you open the discussion again or a key reaches it.

The keys can be turned off in the settings, section "Preferences". The setting is stored in the browser, like the theme.

## The newest articles

"Newest" in the sidebar, below "Discover groups", shows the articles of all your subscribed groups in one list, the newest first. It is the page Wardroom opens with once you have subscribed to a group.

- **Every entry is one article,** not a discussion: its subject, author, group and date, and the beginning of its text if you have opened it before.
- **Unread articles are bold.** Looking at the list marks nothing as read.
- **A click opens the discussion** at that article.
- **The order is by the date of the article.** Older articles that you load in a group later appear further down, at their date.
- Authors, discussions and subject words you ignore are left out.
- An article without a date is not in the list, and neither is one dated more than a day in the future, because such a date is wrong.

## Classic view

Wardroom can show a group the way classic newsreaders do: a compact list of subjects, and the article you select. Choose "Classic" under "View of a group" in the settings, section "Preferences". The choice applies to all groups and is stored in the browser, like the theme.

- **Where the article is shown** is your choice, under "Reading pane of the classic view" in the same section. "On the right" gives three columns: your groups, the list and the article. "At the bottom" shows the list as a table at full width, with the article under it.
- **The line between the list and the article can be dragged** to give one of them more room. A double click puts it back. With the keyboard, move to the line with Tab and use the arrow keys.
- **The list** shows every discussion as one row with the subject, the author, the date, the number of replies and how many articles of it are unread. In the table, a click on "Date" or "Replies" sorts the list by it. A second click turns the order, and a third brings back the usual one. The arrow in front of a row opens the discussion and shows its replies indented below it.
- **Above the list,** next to the name of the group, are the menu for the order of the list and the buttons of the group as icons. Point at an icon to see what it does.
- **Unread articles are bold**, with a dot. A discussion is bold while it has an unread article.
- **A click on a row shows its article** and marks it as read. Reply, "Mark as unread", "Ignore author", "Mark thread as read" and "Ignore thread" are there, as on the page of a discussion.
- **With the keyboard:** the arrow keys up and down show the next and the previous article, the arrow right opens a discussion and the arrow left closes it. The keys of "Reading with the keyboard" work too: `N` shows the next unread article, and `Space` scrolls the article.
- **In a window that is not wide enough** for three columns, the article is always below the list. On a phone or in a narrow window Wardroom shows the cards, whatever you chose.

## Finding groups

"Discover groups" lists the groups of your server, 50 per page. Below the list you go to the first, the previous, the next or the last page, or you type a page number and press Enter.

- **Binary groups are hidden.** Groups whose names show that they carry files, such as `alt.binaries.*`, do not appear in the list. To see them, turn "Hide binary groups" off in the settings, section "Ignored", and save.
- **Ignore a group** with the button with the crossed-out eye in its row. The group no longer appears in the list. A group you are subscribed to cannot be ignored.
- **A few groups are ignored from the start:** `misc.phone.mobile.android`, `alt.dvdnordic.org`, `free.usenet`, `free.pt`, `a2i.b`, `zzz.3`, `de.comp.os.ms-windows`, `de.alt.sources.amiga`, `aa.alt.dvd` and `ab.alt.bitburger`. To see one of them, remove it in the settings, section "Ignored", list "Groups".
- A group you are subscribed to always stays in the sidebar.
- **A group you subscribe to starts without unread articles.** Wardroom fetches its newest articles, and they count as read. The unread count shows what arrives afterwards.
- **Above 500 unread articles,** the sidebar shows "500+".

## Searching

The search field is at the top of every page of a group. Type one or more words and press Enter.

- **In a group, the field searches that group.** It shows the group name as a label.
- **To search all your subscribed groups,** remove the label with its "×", or press Backspace in the empty field. After a search in one group, the results page also has the link "Search all groups".
- The label is back when you open another group.
- **What is searched:** the subject and the author of every article Wardroom has synchronized, and the text of the articles you have opened. Wardroom loads the text of an article only when you open it, so the text of an article you never opened is not found.
- **All words must be found**, in the subject, the author or the text. Only whole words match: "java" does not find "JavaScript".
- **A phrase in quotes** finds these words in this order: `"compile time"`.
- Upper and lower case and accents do not matter: "cafe" finds "Café".
- There are no other operators. Signs such as `*`, `-` or `AND` are searched as text.
- The best matches come first; a word in the subject counts more than one in the text. A result opens its discussion at the article that was found.
- Authors, discussions and subject words you ignore are left out.

## Posting to several groups

A new discussion goes to the group you write it in, and a reply to the groups of the article you answer. The editor shows these groups in the field "Newsgroup" above the subject, and you can change them.

- **Remove a group** with the button next to its name. When an article went to many groups and your reply concerns only one, remove the others.
- **Add a group** by typing a part of its name in the field and choosing one of the suggestions. Only groups of your server that take posts are offered.
- **"Follow-ups to"** appears with more than one group. Choose the group where the replies to your post should go, so the discussion stays in one place.
- **Keep the list short.** Many servers and readers treat a post to many groups as spam. Wardroom warns from four groups on and sends to ten at most.
- **If you remove the group you are in,** your post does not appear there. Wardroom shows it in another group of the post that you subscribe to, and tells you where it went.

## Ignoring

Ignoring hides what you do not want to see. It deletes nothing and marks nothing as read: when you stop ignoring, everything is shown as before. The settings section "Ignored" lists everything you ignore, each with a "Remove" button.

| What | How | Effect |
|---|---|---|
| An author | "Ignore author" in the menu of an article | Articles of the author are one line; discussions the author started are hidden |
| A discussion | "Ignore thread" on its card or on its page | The discussion is hidden, also when new replies arrive |
| A group | The button in its row of the group list | The group is hidden in the group list |
| A word in subjects | Typed in the settings section "Ignored", for all groups or for one | Discussions with the word in their subject are hidden |

About words in subjects:

- Upper and lower case do not matter, and only whole words match: "java" hides "Java 25 released", not "JavaScript tips".
- A phrase such as "for sale" matches these words in this order.
- Punctuation counts as a space: "C++" is the same as "C".
- The subject of the first article of a discussion decides. A reply with the word does not hide a discussion.
- A hidden discussion that you open through a link is shown, with a note that names the word.

## On a phone and with a screen reader

- On a narrow screen the sidebar is a menu. Open it with the button at the top left; it closes when you choose a group or a page.
- Some buttons show only their icon on a narrow screen. Hold a finger on one, or point at it, to see what it does.
- The first Tab on every page reaches "Skip to content", which jumps past the sidebar.
- A screen reader announces the heading of a page when you open it, the level of each reply in a discussion, and the start and the end of a synchronization.
- Some screen readers use single keys themselves. If Wardroom's keys get in the way, turn them off in the settings, section "Preferences".

## Wardroom as an app on a phone

You can put Wardroom on the home screen of a phone. It then opens like an app: with its own icon, and without the address bar of the browser.

- Open Wardroom in the browser of the phone. In the menu of the browser, or in its menu for sharing, choose "Add to Home Screen" or "Install app". The name differs between browsers.
- It works on a computer too, in browsers that install web apps.
- It is the same Wardroom as in the browser. It needs the connection to your Wardroom and does not work offline.
- A link in an article opens in the browser, not in the app.
- The bar at the top of the phone takes the color of the theme you chose.

Two things to know:

- **Some browsers offer to install an app only over HTTPS.** If the entry is missing, check that you open Wardroom with an address that starts with `https://`. A bookmark on the home screen works without it, but opens with the address bar.
- **On an iPhone, the app has its own login.** It does not share it with the browser, so you log in once more in the app.

## Login and security

### How long you stay logged in

- Without "Remember me", you are logged out 30 minutes after the browser stopped talking to Wardroom. In practice this means: 30 minutes after you closed the browser or the tab, or after the computer went to sleep.
- An open page keeps you logged in, also in a tab in the background.
- With "Remember me", the browser stays logged in for 7 days after its last visit.

### Two-factor authentication

With two-factor authentication, a login needs your password and a 6-digit code from an authenticator app on your phone. Any app that supports time-based codes (TOTP) works.

**Turning it on**

1. Open the settings, section "Account", and choose "Turn on" under "Two-factor authentication".
2. Enter your password.
3. Scan the QR code with your authenticator app. If you cannot scan it, type the secret below the code into the app.
4. Enter the code the app shows. Until then, nothing changes.
5. Wardroom shows 10 recovery codes. Copy or download them and keep them in a safe place. They are shown only once.

The clocks of your phone and of the computer Wardroom runs on must be right; the codes depend on the time.

**Logging in**

After your password, Wardroom asks for the code. You have 5 minutes for it. Instead of a code from the app, you can enter a recovery code.

**Recovery codes**

- Each recovery code works once. The settings show how many are left.
- "Create new recovery codes" gives you 10 new ones. The old ones stop working.

**Turning it off**

"Turn off" in the same place asks for your password and a code. A recovery code works here too.

**Lost phone**

- Log in with a recovery code. Then turn two-factor authentication off, and on again with your new phone.
- Without recovery codes, reset the password as described under [Forgotten password](#forgotten-password). This also turns two-factor authentication off.

### Logins in the log

Wardroom writes every login to its log, so you can see attacks and from where your account was used:

```text
WARN  ... Failed login from 203.0.113.7
WARN  ... Too many failed logins in a row; the next login has to wait 1 second
INFO  ... Login from 192.168.1.20
```

- The address is the one the connection came from. Behind a reverse proxy, the line may also show `(X-Forwarded-For: ...)` with the address the proxy reported. Anyone who reaches Wardroom directly can make this value up.
- After 5 failed logins in a row with your username, every further login with it has to wait, up to 60 seconds. This also holds after a restart. Attempts during the waiting time are not logged one by one.
- Logins with another username never make you wait. So choose a username that is hard to guess: somebody who knows it can hold up your login with wrong passwords. Sessions that are open keep working.
- A wrong code of two-factor authentication in the settings counts like a failed login. The log then says `Wrong code for two-factor authentication in the settings`.
- The entered username and password are never logged.
- With these lines, a tool of your choice can block addresses that keep failing.

## Wardroom on Windows

Wardroom runs on Windows 11 as an app, without Docker. It is the same Wardroom as in the container, in a window of its own. Other versions of Windows are not tested.

### Installing

With winget, in a terminal:

```
winget install stekhub.Wardroom
```

Or download `Wardroom-….msi` from the [releases](https://github.com/stekhub/wardroom/releases) and open it. The installer asks for the folder and for the shortcuts.

- Wardroom is installed for your Windows user only, to `%LOCALAPPDATA%\Programs\Wardroom`. It needs no administrator rights.
- It brings its own Java. Nothing else has to be installed.
- The installer is not signed. When you open the downloaded file, Windows may say "Windows protected your PC". Choose "More info" and then "Run anyway". winget checks the file itself and does not show this.

### The window and the notification area

- Open Wardroom from the Start menu. A short start page is shown until Wardroom is ready.
- The window is a window of Microsoft Edge without an address bar. It has its own profile, apart from your Edge, and it does not offer to translate pages. Without Edge, Wardroom opens in your default browser.
- A link in an article opens in your default browser, after the usual question.
- Closing the window does not quit Wardroom. It keeps your groups up to date, and its icon stays in the notification area. A double-click on the icon opens the window again.
- A right-click on the icon shows the menu: "Open", "Start with Windows", "Reset account…" and "Quit".
- "Start with Windows" starts Wardroom without a window when you log in to Windows. It is off unless you turn it on.
- "Quit" ends Wardroom. It also ends when you log off or shut down Windows.
- Wardroom can only be reached from your own computer, not from other devices in your network.

### Updating

```
winget upgrade stekhub.Wardroom
```

Or install the MSI of the new version over the old one. A running Wardroom is closed by the installer; open it again from the Start menu. Your data is kept. The hint about a new version works as described under [Backups and updates](#backups-and-updates) and names the winget command.

### Where the data is

Everything Wardroom stores is in `%LOCALAPPDATA%\Wardroom`. Paste this into the address bar of the File Explorer to open it.

| In the folder | Content |
|---|---|
| `wardroom.db` | The database |
| `credentials.dpapi` | The encryption key, protected by Windows for your Windows user |
| `backups` | Copies of the database from before updates |
| `logs` | The log, one file per day, kept for 7 days |
| `window` | What the window stores, for example the theme and "Remember me" |

- **Backup:** choose "Quit" in the menu of the icon, copy the folder, and start Wardroom again.
- **Going back to an earlier version** works as described under [Backups and updates](#backups-and-updates): quit Wardroom, install the MSI of the earlier version, and copy the backup over `wardroom.db`.
- **More detail in the log:** the log is in `logs\wardroom.log`.

### Forgotten password

Choose "Reset account…" in the menu of the icon. Wardroom deletes the account and opens the window, where you create a new one. As with the reset in a container, your groups, articles and read state are kept; the NNTP login and two-factor authentication are removed.

### After moving the data to another computer or Windows user

The key in `credentials.dpapi` can only be read by the Windows user that created it, on the same computer. A copy of the folder alone does not give away your NNTP password. It also means that after moving the folder, Wardroom cannot read the key and creates a new one, as described under [Lost key file](#lost-key-file): enter the NNTP password again, and set up two-factor authentication again. Wardroom keeps the old file as `credentials.dpapi.unreadable`.

### Uninstalling

Uninstall Wardroom in the Windows settings under "Apps", or with `winget uninstall stekhub.Wardroom`. This also removes "Start with Windows". The data folder `%LOCALAPPDATA%\Wardroom` is kept, so a new installation finds your data again. Delete the folder yourself if you no longer need it.

## Backups and updates

**Backup**

Everything Wardroom stores is in the `config` directory.

1. Stop the container: `docker compose stop`
2. Copy the `config` directory.
3. Start the container again: `docker compose start`

To restore, stop the container, put the copy back and start the container.

**Update**

Wardroom never updates itself. When a newer version is released, the settings button in the sidebar gets a small dot, and the settings section "About" says "Wardroom 1.1.0 is available." with a link to the release notes. "Dismiss" hides the hint until the next version.

To update:

```bash
docker compose pull
```

```bash
docker compose up -d
```

The image has three kinds of tags:

| Tag | Meaning |
|---|---|
| `latest` | The newest release. The reference Compose file uses it. |
| `0.9` | The newest release of 0.9, for example 0.9.2. |
| `0.9.0` | Exactly this release. It never changes. |

The [releases](https://github.com/stekhub/wardroom/releases) list what changed in each version.

Before Wardroom changes the database for a new version, it saves a copy in `config/backups`. It keeps the two newest copies.

**What the check for new versions sends**

- Once a day, and 5 minutes after the start, Wardroom asks GitHub for the latest release of the project.
- The request has the version of Wardroom, for example `Wardroom/1.0.0`. It has nothing about you, your server or your groups.
- GitHub sees the address the request comes from, as with any request on the internet.
- "Check for new versions" in the settings section "About" turns the check off. Then Wardroom contacts nothing but your NNTP server.
- When the check fails, for example without an internet connection, Wardroom writes one line to the log and tries again the next day.

**Going back to an earlier version**

The name of a copy says which version of Wardroom left the data. For example, `wardroom-0.9.0-schema13-20270115T093000123Z.db` is the data as Wardroom 0.9.0 left it. Use the copy whose version you go back to.

1. Stop the container: `docker compose stop`
2. In the Compose file, set the image to that version, for example `ghcr.io/stekhub/wardroom:0.9.0`.
3. Copy the backup over the database, and delete the files `wardroom.db-wal` and `wardroom.db-shm` next to it if they exist:

   ```bash
   cp config/backups/wardroom-0.9.0-schema13-20270115T093000123Z.db config/wardroom.db
   ```

4. Start the container: `docker compose up -d`

Everything that changed after the update is lost, for example articles read since then. An earlier version does not start with the database of a newer one; it names the backup directory in the log.

## Troubleshooting

### Forgotten password

The password cannot be reset in the browser. Reset it by deleting the account in the database:

1. Stop the container: `docker compose stop`
2. Delete the account with any SQLite tool, for example:

   ```bash
   sqlite3 config/wardroom.db "DELETE FROM wardroom_user;"
   ```

3. Start the container: `docker compose start`
4. Open Wardroom and create a new account.

Your subscriptions, cached articles and read state are kept. For security, the stored NNTP username and password are removed; enter them again in the settings. Two-factor authentication is turned off with the reset.

### Lost key file

Wardroom encrypts the stored NNTP password and the secret of two-factor authentication with a key in `config/credentials.key`. If this file is lost, Wardroom creates a new key at the next start:

- It asks you to enter the NNTP password again.
- With two-factor authentication on, codes from your authenticator app are no longer accepted, and the log says so. Log in with a recovery code, turn two-factor authentication off and turn it on again. Without recovery codes, reset the password as described under [Forgotten password](#forgotten-password).

Nothing else is affected.

If the file exists but is damaged, Wardroom does not start and names the file in the log. Restore the file from a backup, or delete it to get a new key.

### Posting is not allowed

Your posts are refused with "Posting is not allowed", although the connection test says "Posting: available".

- Some providers take posts only on a separate server. Your provider's help pages name its host.
- Open the settings, section "Server", and tick "Use a separate server for posting". Enter the host, the port and the TLS mode of that server.
- Leave "Use the same login as for reading" ticked if the posting server takes the login you read with. Otherwise untick it and enter the login of the posting server.
- "Test connection" then tests both servers. The posting line is about the posting server.

Some providers also need posting to be activated for your account first.

### More detail in the log

Wardroom writes its log to the container output:

```bash
docker compose logs -f wardroom
```

For more detail, add `WARDROOM_LOG_LEVEL=DEBUG` to `environment` in the Compose file and start the container again.

### Memory

Wardroom limits the memory Java may use for its data to 160 MB, and gives the part it does not need back to the system. With what Java and the database need besides, the container uses about 300 MB, and up to about 370 MB during large work.

- **If the log shows `OutOfMemoryError`,** raise the limit. This can happen on a server with very many groups or with very large articles. Add this to `environment` in the Compose file and start the container again:

  ```yaml
  - JAVA_OPTS=-Xmx256m -XX:+UseSerialGC -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:TieredStopAtLevel=1
  ```

- **On a machine with much memory** you do not need to change anything. A higher limit does not make Wardroom faster.
- The value replaces the default, so keep the other four options unless you know that you want another setting.

## Advanced: keeping the encryption key outside the data directory

**How the NNTP password is stored**

Wardroom needs the password of your NNTP server every time it connects, so it has to store it. It stores the password encrypted in the database. The key for it is the file `config/credentials.key`, which Wardroom creates on the first start. The secret of two-factor authentication is stored in the same way, with the same key.

**The weak point of the default**

By default, the key is in `config`, next to the database. A copy of `config`, such as a backup, then contains everything needed to read the password.

**What you can do**

Keep the key in another place: a file outside the data directory that you pass to the container as a Docker secret. Backups of `config` then no longer contain the key.

- This protects copies of your data, for example a backup that gets into the wrong hands.
- It does not protect a running host that someone else controls, because Wardroom needs the key while it runs.

This step is optional. It is worth doing when backups of `config` leave the host, for example to a cloud storage.

**Steps**

1. Create a key file with 32 random bytes, in a directory that is not part of your `config` backups:

   ```bash
   head -c 32 /dev/urandom > wardroom.key
   ```

2. Pass it to the container as a secret and name it in `WARDROOM_ENCRYPTION_KEY_FILE`. Docker makes a secret available inside the container as a file below `/run/secrets`:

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
         - WARDROOM_ENCRYPTION_KEY_FILE=/run/secrets/wardroom_key
       volumes:
         - ./config:/config
       secrets:
         - wardroom_key

   secrets:
     wardroom_key:
       file: /path/outside/config/wardroom.key
   ```

3. Start Wardroom again: `docker compose up -d`

Notes:

- The key file must be readable by the user set with `PUID`.
- If the file is missing or does not contain exactly 32 bytes, Wardroom does not start and names the file in the log. It never creates the key in this location itself.
- Back up the key file separately. If it is lost, see [Lost key file](#lost-key-file).
- **Switching an existing installation:** instead of step 1, move `config/credentials.key` to the new location. The stored password stays valid. If you create a new key instead, Wardroom asks for the NNTP password again.
- If `config/credentials.key` still exists after switching, Wardroom ignores it and says so in the log. You can delete it once the setup works.

## Building from source

You need JDK 25 and, for the image, Docker. Maven, Node.js and pnpm are downloaded by the build.

Build and run all tests (on Windows use `mvnw.cmd`):

```bash
./mvnw verify
```

Build the image locally:

```bash
docker build -t ghcr.io/stekhub/wardroom:latest .
```

Then start it with the Compose file from the [quick install](../README.md#quick-install).

Build the installer of the Windows app, on Windows, after `mvnw.cmd verify`. It needs the WiX Toolset on the `PATH`:

```
.\windows\build-installer.ps1
```

The MSI is then in `target\windows-installer`.

If you want to change Wardroom, read the [contribution guidelines](../CONTRIBUTING.md).
