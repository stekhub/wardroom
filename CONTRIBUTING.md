# Contributing to Wardroom

Thank you for your interest in Wardroom. This document explains how to contribute.

The planned features are fixed by the specifications and the [implementation plan](docs/implementation-plan.md), so please read "Before you start" first.

## Before you start

- **Bugs and small fixes:** open an issue or send a pull request directly.
- **Anything larger:** open an issue first and describe what you want to change. This avoids work on something that does not fit the planned scope.
- **Security problems:** do not open a public issue. See [Reporting a security problem](#reporting-a-security-problem).

## Specification first

Wardroom uses spec-driven development: behaviour is described before it is implemented.

- A change in behaviour starts with a change to the [specifications](docs/specs/README.md) or a new [architecture decision record](docs/architecture/decisions/README.md) (ADR).
- Accepted ADRs are not rewritten. A changed decision gets a new ADR that supersedes the old one.
- The order of the work is in the [implementation plan](docs/implementation-plan.md).

## Building and testing

You need JDK 25. Maven, Node.js and pnpm are downloaded by the build. On Windows use `mvnw.cmd`.

```bash
./mvnw verify
```

This builds the backend and the frontend and runs all tests. It must pass before you open a pull request.

- New behaviour needs tests. Each specification lists its testing requirements.
- Tests never use a real NNTP server. Use the mock NNTP server in the test sources.
- Passwords, session IDs and encryption keys must never appear in log output or error messages.

More commands are listed in the [user guide](docs/user-guide.md#building-from-source).

**The Windows app**

- `windows/build-installer.ps1` builds the MSI from the jar in `target`, with `jpackage` of the JDK and the WiX Toolset. With `-Type app-image` it builds only the program folder, which needs no WiX: start `target\windows-installer\Wardroom\Wardroom.exe --wardroom.data-dir=<an empty folder>` to try it without touching real data.
- Every push builds the MSI on a Windows machine and checks it (`windows/check-installer.ps1`). To try the installer of a branch, download `wardroom-windows-installer` from the page of the CI run.
- `windows/installer/main.wxs` is the installer definition of `jpackage` with one addition. When the JDK of the build changes, compare it with the one of the new `jpackage`.

## Branches and pull requests

- Work on a branch, never directly on `main`.
- Branch names have a type, a slash and a short lowercase name with hyphens: `feature/…`, `fix/…`, `docs/…` or `chore/…`.
- One topic per pull request. Small pull requests are reviewed faster.
- Describe what you changed, how you verified it, and what you did not verify.

## Code rules

**Backend**

- Java 25 and Spring Boot. Each area is its own module; do not use the internals of another module.
- A class is `public` only when another module or another package of its own module needs it. Everything else is package-private, Spring beans included.
- Dependencies are passed in through the constructor. No field injection.
- Records for value objects and data passed between layers.
- Database changes are plain SQL migrations. Database access uses the classes generated from the schema.
- API errors use Problem Details (RFC 9457).

**Frontend**

- React with TypeScript in strict mode.
- API types are generated from `openapi.json`. Do not write them by hand.
- Run `pnpm format` in `frontend/` before you commit.

**Both**

- Write code that is easy to read. Prefer the explicit solution to the clever one.
- Names say what a thing is, in full words: `serverSettings` and `wireClient`, not `server` and `wire`.
- Comments explain why, not what.

## Using AI tools

Wardroom itself is built with the help of an AI coding assistant, under clear rules. Contributions made with AI tools are welcome under the same rules. Please read the [AI guidelines](docs/ai-guidelines.md).

## Releases

Only the maintainer makes releases.

1. On a branch, set the version in `pom.xml` to the release version without `-SNAPSHOT`, for example `0.9.1`. Merge it.
2. Tag the merge commit on `main` and push the tag:

   ```bash
   git tag v0.9.1
   git push origin v0.9.1
   ```

3. The workflow `Release` tests the commit, builds the image for amd64 and arm64, checks that it becomes healthy on both, publishes it to `ghcr.io/stekhub/wardroom` and creates the GitHub release. It stops if the tag and the version in `pom.xml` differ.
4. The workflow then builds the MSI of the Windows app, checks it, attaches it to the release and opens a pull request for the new version in the package repository of winget.
5. On a new branch, set the version to the next development version, for example `0.9.2-SNAPSHOT`.

**winget**

- The workflow needs the secret `WINGET_TOKEN` of the repository: a personal access token of GitHub (classic) with the scope `public_repo`, which may open pull requests in `microsoft/winget-pkgs`. Without the secret, the step is skipped with a warning.
- Once, for the first release with an MSI, create the package by hand. Download `wingetcreate` from Microsoft and run it with the address of the MSI of the release:

  ```
  wingetcreate new https://github.com/stekhub/wardroom/releases/download/v1.1.0/Wardroom-1.1.0.msi
  ```

  It asks for the details; the package is `stekhub.Wardroom`. Until this package is accepted, the job of the workflow fails, which is expected.
- When the job "Offer the version to winget" fails, the release itself is complete. Read the log of the job, then run the update by hand: `wingetcreate update stekhub.Wardroom --version 1.1.0 --urls <address of the MSI> --submit`.
- To try a manifest before it is sent: `wingetcreate new` and `wingetcreate update` write the manifest to a folder when `--submit` is left out. Allow local manifests once, in a terminal with administrator rights, with `winget settings --enable LocalManifestFiles`. Then `winget install --manifest <folder>` installs from it.

## Reporting a security problem

Please report security problems privately, through GitHub's private vulnerability reporting: open the "Security" tab of the repository and choose "Report a vulnerability".

## License

Wardroom is licensed under the [GNU AGPL-3.0-or-later](LICENSE), with the [additional terms](LICENSE-ADDITIONAL-TERMS.md).

- Your contribution is accepted under the same license.
- There is no contributor license agreement and no sign-off.
- The name "Wardroom" and the logo are covered by the [trademark policy](TRADEMARKS.md).
