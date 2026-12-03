# 026. Windows app

- Status: Accepted
- Date: 2026-11-26, changed on 2026-12-03
- Related: [ADR 0036](../../architecture/decisions/0036-windows-app.md), [ADR 0037](../../architecture/decisions/0037-key-protection-with-dpapi.md), [ADR 0017](../../architecture/decisions/0017-password-reset.md), [ADR 0028](../../architecture/decisions/0028-backup-retention.md), [spec 025](../025-update-hint/spec.md)
- Changes when implemented: the README, the user guide, `CONTRIBUTING.md` and the release workflow

## Scope

Wardroom on Windows 11 without Docker: the desktop mode, the window, the icon in the notification area, the installer and winget. Step 26 of the [implementation plan](../../implementation-plan.md), the first step after 1.0.

The desktop mode is for Windows only. An app for macOS or Linux needs its own key store, start entry, window and package; it is not part of this step and would get a switch of its own.

## Decisions

Decided by the owner on 2026-11-23 and 2026-11-26:

1. The same application as the image, with a desktop mode on top, turned on by one switch that only the installer sets (ADR 0036).
2. A web server on `127.0.0.1` only, with a check of the `Host` header, and the login kept (ADR 0036).
3. The key is protected with DPAPI in the desktop mode, and stays a key file everywhere else (ADR 0037).
4. The window is Edge in app mode; without Edge, the default browser.
5. An icon in the notification area with "Open", "Start with Windows" and "Quit". "Start with Windows" is off by default.
6. An MSI with the Java runtime, installed per user, through winget and as a download on the release page. Not signed at first.

Decided by the owner on 2026-12-03, after a check of the spec against release 1.0:

7. Windows 11 only. Windows 10 reached the end of its support and is not tested; the user guide does not promise it.

## Details added by the AI assistant

Open to a veto by the owner:

1. The port is picked once and used again, so what the browser stores for the window is kept (ADR 0036).
2. The window has a profile of its own in the data folder, without the extensions and history of the owner's Edge (ADR 0036).
3. The log is also written to files in the data folder, because nobody sees the standard output (ADR 0036).
4. Closing the window does not quit Wardroom; it keeps synchronizing in the notification area. The first time, a message says so. "Quit" in the icon's menu ends it.
5. A second start opens a window of the running Wardroom instead of starting it twice.
6. The icon's menu has "Reset account…", because a Windows computer usually has no SQLite tool for the reset of ADR 0017.
7. The update hint of spec 025 shows the winget command in the desktop mode.

Proposed by the AI assistant and accepted by the owner on 2026-12-03:

8. A double-click on the icon opens the window, as "Open" does.
9. The launcher starts Java with the memory options of the image, with which the measurements with millions of articles were made ([performance measurements](../../architecture/performance-measurements.md)).
10. Wardroom is installed to `%LOCALAPPDATA%\Programs\Wardroom`, the place of programs installed per user, so the program and the data folder `%LOCALAPPDATA%\Wardroom` never share a folder.
11. Uninstalling removes the entry of "Start with Windows", so Windows keeps no start entry that points to a removed program.
12. When Windows asks programs to close, Wardroom quits as with "Quit": at logoff, at shutdown and when an installer has to replace the running version. winget installs silently and cannot ask the owner to quit first.
13. The login stays as it is. With "Remember me", the window stays logged in for 7 days after its last use. A one-time token that logs in without a password (ADR 0036) is not part of this step.

Added by the AI assistant while building the application on 2026-12-03, open to a veto:

14. A status address without a login, `/windows-app/start-status`, for the start page and for a second start. It says only that this is Wardroom and whether it is starting, running or failed.
15. "Quit" also closes the window, and "Reset account…" closes it and opens a new one.
16. "Start with Windows" can only be chosen when Wardroom was started by the installed program.
17. A key that cannot be used is renamed and kept: `credentials.dpapi.unreadable` and `credentials.dpapi.replaced`.
18. The icon has a variant for a dark and one for a light taskbar.

Decided by the owner on 2026-12-03, after the test of the application:

19. A link of an article opens in the default browser of the owner. The window is a browser with a profile of its own, without the owner's logins, bookmarks and extensions, so the target is not opened there. "Continue" in the question of spec 007 asks the backend, which asks Windows to open the address. The backend checks the address again: only a valid `http` or `https` address with a host is opened, never a file, a program or another scheme. The address is not logged.
20. The window gets its icon from Wardroom, in the sizes Windows asks for.

Added by the AI assistant while building the installer on 2026-12-03, open to a veto:

21. CI builds and checks the MSI at every push, and the release workflow uses the same job. The MSI of a run can be downloaded and tried before a release.
22. The launcher also gets `-Xms32m`, so Java does not take its whole heap at the start on a computer with much memory.
23. The Start menu entry is in a group "Wardroom".
24. The icon of the program is the logo on a white tile with rounded corners.

Added by the AI assistant after the owner's test of the installer on 2026-12-03, open to a veto:

25. Wardroom finds its window by the profile of the window, not by the process it started. So a window that a second start opened also gets the Wardroom icon, and closing it is noticed.
26. A second start brings the open window to the front. It opens a new window only when none is open.
27. The pages of the installer show the Wardroom logo in place of the pictures of the installer toolset.

Decided by the owner on 2026-12-03, after the test of the installer:

28. The window does not offer to translate the page. On a Windows that is not in English, Edge would offer to translate Wardroom itself at the first start. The price: an article in another language cannot be translated in the window either.

## User stories

- As the owner, I install Wardroom on Windows with one command and open it from the Start menu, like any other program.
- As the owner, Wardroom keeps my groups up to date while my computer is on, if I want it to.
- As the owner, a backup of my user folder does not give away my NNTP password.

## Functional requirements

**Installing and updating**

- `winget install stekhub.Wardroom` installs Wardroom for the current user, without an administrator prompt. `winget upgrade stekhub.Wardroom` updates it.
- The MSI from the release page installs the same way when it is opened. It asks for the folder and the shortcuts; winget installs silently with the defaults: a Start menu entry and a desktop shortcut.
- Wardroom is installed to `%LOCALAPPDATA%\Programs\Wardroom`.
- A new version replaces the old one. A running Wardroom is asked to close by the installer and quits as with "Quit"; a new start opens the new version.
- The data folder is `%LOCALAPPDATA%\Wardroom`. Uninstalling leaves it in place, so a new installation finds the data again. The user guide says how to delete it.
- Uninstalling removes the entry of "Start with Windows".
- Backups before migrations work as in the image (ADR 0028), in the data folder.

**Starting**

- Opening Wardroom starts it and shows a short start page in the window until the application is ready, then the login or the setup wizard.
- A second start, while Wardroom runs, brings the window of the running application to the front, or opens one when none is open, and exits.
- Wardroom finds the running application through a file in the data folder with its port and process ID, and checks that the port answers as Wardroom. A file left behind by a crash is ignored.

**The window**

- Edge in app mode at `http://127.0.0.1:{port}`, without an address bar or tabs, with the Wardroom icon and the profile of the data folder. Its offer to translate pages is switched off.
- Without Edge, the default browser opens the same address.
- Closing the window leaves Wardroom running. The first time, a message of the icon says "Wardroom keeps running in the notification area. Quit it there."

**The icon in the notification area**

- Its menu: "Open", "Start with Windows" (a check mark), "Reset account…", "Quit". A double-click on the icon opens the window.
- "Start with Windows" starts Wardroom without a window when the owner logs in to Windows. It is stored in the registry of the current user, under `Run`.
- "Reset account…" asks "Delete the Wardroom account? You then create a new one. Your groups, articles and read state are kept; the NNTP login and two-factor authentication are removed." On confirmation, it does the reset of ADR 0017 and opens the window at the setup wizard.
- "Quit" stops synchronization, closes the database and ends Wardroom.

**Logoff, shutdown and updates**

- When Windows asks programs to close, at logoff, at shutdown or for an installer, Wardroom quits as with "Quit".

**Desktop mode in the application**

- The rules of ADR 0036 and ADR 0037: `127.0.0.1` only, the `Host` check, the port, the log files, the key with DPAPI.
- The settings section "About" shows "Windows app" next to the version.
- The update hint (spec 025) adds "Update with: winget upgrade stekhub.Wardroom".

## Release workflow

- The workflow of the image stays as it is. A second job on a Windows machine of GitHub builds the MSI from the same jar with `jpackage`, starts it once in the desktop mode as a check, and attaches it to the release. The job is a workflow of its own, `windows-installer.yml`, which CI also calls; it builds the jar on the Windows machine and runs the tests there.
- Then `wingetcreate update stekhub.Wardroom` opens a pull request for the new version in Microsoft's package repository, with the token stored as a secret of the repository.
- When the winget step fails, the rest of the release is not affected. `CONTRIBUTING.md` says what to do.
- Once, by hand: `wingetcreate new` with the first MSI creates the package `stekhub.Wardroom`.

## API contracts

- `GET /api/about` gains `windowsApp` (boolean).
- `GET /windows-app/start-status`, only in the desktop mode and without a login: `{"application": "Wardroom", "status": "RUNNING"}`. The start page answers the same address with `503` and the status `STARTING` or `FAILED`. It is not part of the OpenAPI specification.
- `POST /api/windows-app/open-link` with `{"url": "https://…"}` opens the address in the default browser: `204`; `400` with the field `url` for anything but a valid `http` or `https` address; `404` when Wardroom does not run as the Windows app, as in the container. It needs the login and the CSRF token like every other endpoint that changes something. It is part of the OpenAPI specification in every mode, so the frontend has its types.
- No other endpoint. The icon's menu works in the process, not over HTTP.

## Technical design

- A module `windows` holds the switch, the port, the window, the icon and "Start with Windows". The name says that it is for Windows only. Other modules do not depend on it, apart from the kind of key protection in the `platform` module (ADR 0037).
- The `Host` check is a filter before Spring Security, active only in the desktop mode.
- The icon uses `java.awt.SystemTray`. The registry and DPAPI are reached through JNA.
- How Java learns that Windows asks it to close, without a console window, is checked at the start of the step. If the JVM ends without running its shutdown hooks, the module `windows` listens for the request of Windows itself. Checked on 2026-12-03 with a start by `java`: the JVM runs its shutdown hooks, and Wardroom closes in order. It is checked again with the launcher of the installer. Checked on 2026-12-03 with the launcher of `jpackage`: the same.
- The file log is switched on by the Spring profile `windows-app`, which the start of the desktop mode sets.
- The log files use the logging of Spring Boot with a rolling file, active only in the desktop mode.
- `jpackage` builds the MSI with `--win-per-user-install`, `--win-upgrade-uuid` (fixed), `--install-dir` (`Programs\Wardroom` below `%LOCALAPPDATA%`), `--win-menu`, `--win-shortcut`, `--win-dir-chooser` and `--win-shortcut-prompt`, and the launcher with `-Dwardroom.windows-app=true` and the memory options of the image (`JAVA_OPTS` in the `Dockerfile`).
- The removal of the entry of "Start with Windows" is added to the installer definition of `jpackage` through its resource folder (`--resource-dir`). Where `jpackage` puts a per-user installation by default is checked at the start of the step. The addition is a step in `windows/installer/main.wxs` that deletes the value with `reg.exe`, only when the program is removed. The check of the built MSI asserts the folder of the installation.

## Data model changes

None. The data folder gets the files `desktop.port` (the port, the process ID and whether the message after the first close was shown), `credentials.dpapi`, `logs\` and `window\` (the profile of the window).

## Error handling

| Situation | Behavior |
|---|---|
| The switch is set on another system than Windows | Wardroom does not start; the log names the reason |
| `WARDROOM_ENCRYPTION_KEY_FILE` is set in the desktop mode | Wardroom does not start; the log names the reason (ADR 0037) |
| The key cannot be decrypted, for example after moving the data folder | A new key is created, as for a lost key file (ADR 0025, ADR 0035); the log says so |
| The stored port is taken | Another free port is picked and stored; the log says so |
| A request with another `Host` | `421`, logged at `DEBUG` |
| Wardroom does not start within 60 seconds | The start page says so and names the log folder |

## Security considerations

- Loopback only and the `Host` check (ADR 0036). The login stays.
- The key is protected with DPAPI (ADR 0037).
- "Reset account…" is reachable only from the owner's own Windows session, like a tool on the owner's own computer.
- The window's profile is kept apart from the owner's Edge.

## Testing requirements

- Unit tests: the `Host` check (allowed and refused values, also with another port); picking and reusing the port; finding a running application and ignoring a stale file.
- Integration tests: the desktop mode refuses another `Host`; `GET /api/about` reports it; the switch on another system and `WARDROOM_ENCRYPTION_KEY_FILE` stop the start. The DPAPI calls are tested on a Windows runner only.
- An unprotected `credentials.key` is protected and deleted, and the stored password is still readable.
- The release workflow starts the built MSI once in the desktop mode and checks that it answers.
- By hand, on Windows 11: installing with the MSI and with winget, the window, the start page, a second start, closing and the message, a double-click on the icon, "Start with Windows", "Reset account…", "Quit", logoff and shutdown while Wardroom runs, an update over a running version, uninstalling with "Start with Windows" turned on.

## Implementation tasks

1. The switch, the `Host` check, the port and the log files.
2. DPAPI as a second kind of key protection, and the move of an unprotected key (ADR 0037).
3. The module `windows`: window, start page, second start, icon and its menu, quitting when Windows asks.
4. `jpackage` and the Windows job of the release workflow; the winget step.
5. Update the README, the user guide (installing, updating, the data folder, the SmartScreen warning, lost key after moving, Windows 11 only) and `CONTRIBUTING.md`.
