# Wardroom

Wardroom is a free, open-source (AGPL), self-hosted NNTP Usenet client with a modern web UI. One Docker container, one owner account, one NNTP server in the MVP.

## Where things are

| Path | Content |
|---|---|
| `docs/product/brief.md` | Original project brief; parts are superseded by ADRs, which say so |
| `docs/product/ui-concept.md` | Layout, visual design, wizard, settings page, shared interaction rules |
| `docs/product/group-icons.md` | Group icon rules and keyword table |
| `docs/architecture/decisions/` | ADRs; the index in its `README.md` shows which are superseded |
| `docs/architecture/data-model.md` | Tables, columns and lifecycle rules |
| `docs/architecture/performance-measurements.md` | Times with 4 million articles, before and after ADR 0038 to 0043, and what is still slow |
| `docs/specs/NNN-*/spec.md` | Feature specifications, all Accepted |
| `docs/user-guide.md` | Guide for people who run Wardroom; the README links to it (ADR 0031) |
| `docs/ai-guidelines.md` | How the AI assistant is used and which rules keep humans in control; binding for this work |
| `CONTRIBUTING.md` | Contribution guidelines for people |
| `docs/open-questions.md` | Undecided items and the list deferred beyond the MVP |
| `docs/implementation-plan.md` | Implementation steps, their order and status; **read it first when implementing** |
| `docs/accessibility-checklist.md` | The manual accessibility check of every step that changes the frontend (spec 015) |

## Source of truth

- The docs are the specification. Implement what they say; do not add features, settings or endpoints they do not describe.
- Precedence: a newer ADR over an older one it supersedes; ADRs and specs over the brief.
- If a spec is ambiguous, contradicts another document or turns out to be wrong during implementation: stop, describe the problem and propose a fix. Do not decide silently. Accepted ADRs are never rewritten; a changed decision gets a new ADR.
- Anything in "Deferred beyond the MVP" or a spec's "not part of the MVP" stays out.

## Working with the owner

- Discussions: propose numbered points, the owner approves or changes them, then document. Mark your own additions as such so they can be vetoed.
- Keep the MVP simple; further features are added on demand.
- Commit and push only when the owner asks, each time. Work on a branch, never directly on `main`.
- Branch names: a type prefix, a slash and a short lowercase name with hyphens. `feature/step-NN-short-title` for implementation steps; `fix/`, `docs/` and `chore/` for other work.
- Write user-facing docs in English, in short, plain sentences.
- Do not mention other applications or application stacks in the docs.
- Keep personal motives of the owner out of the docs.

## Implementation rules

**Backend** (ADR 0002, 0003, 0005, 0006)

- Java 25, Spring Boot 4, Maven Wrapper, Spring Modulith; module boundaries are verified in a test.
- Visibility: in a module's base package, `public` only for what other modules may use. In sub-packages such as `internal`, classes and constructors are package-private, Spring beans included; `public` there only when another package of the same module needs the type.
- SQLite with Flyway (plain SQL migrations) and jOOQ generated from the migrated schema; generated code is not committed. Migration rules in ADR 0004.
- In migrations, declare columns for times in milliseconds and for article numbers as `BIGINT`; jOOQ maps `INTEGER` to 32-bit numbers.
- Configuration via `@ConfigurationProperties` records with Bean Validation. Records for value objects and DTOs. Lombok only for `@RequiredArgsConstructor`, `@Slf4j`, `@Builder`; no `@Data` on domain classes.
- NNTP only through Wardroom's own `NntpClient` adapter around Apache Commons Net; circuit breaker with Resilience4j and retries with Spring Framework, as in ADR 0006 and 0026.
- API errors as Problem Details (RFC 9457).
- Variable, field and parameter names say what the thing is, in full words that match its type: `serverSettings` and `wireClient`, not `server` and `wire`. No abbreviations and no single letters, except `e` in a catch block and loop counters.

**Frontend** (ADR 0007, UI concept)

- React 19, TypeScript strict, Vite, React Router 7, TanStack Query, shadcn/ui with Tailwind v4, Lucide icons, React Hook Form with Zod, pnpm.
- The API client is generated from the committed `openapi.json` (ADR 0027); never hand-write API types.
- Follow the visual design rules in the UI concept: design tokens, Inter bundled, skeletons, tooltips on icon buttons, WCAG 2.2 AA, in the light and the dark theme (spec 013). Colors come only from the tokens in `src/index.css`, never from the Tailwind palette.

**Tests** (ADR 0008, 0030)

- Every spec's "Testing requirements" are implemented with the step.
- Integration tests use a real SQLite database and the mock NNTP server from the test sources. Never a real NNTP server.
- NNTP fixtures keep exact CRLF line endings.
- Frontend: Vitest, React Testing Library, MSW.
- Unit tests without Spring for pure logic; `mvnw verify` must pass before a step goes to "In review".

**Logging** (ADR 0029)

- Standard output only, `INFO` by default.
- Anything a server or article sends that violates the protocol is logged as a `PROTOCOL_ANOMALY` line with a stable `kind`; never skip such data silently.
- Escape untrusted text before logging it.

**Security**

- Never log, return or include in errors passwords, password hashes, session IDs or the encryption key. Never log article bodies.
- Article content, subjects and names are untrusted and rendered as text, never as HTML.

## Commands

Run from the repository root with JDK 25. Maven, Node.js and pnpm are downloaded by the build; on Windows use `mvnw.cmd`.

| Command | Purpose |
|---|---|
| `./mvnw verify` | Full build: backend, frontend, all tests, coverage report in `target/site/jacoco`. The build gate (ADR 0030) |
| `./mvnw test -Dtest=ClassName` | One backend test class |
| `./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"` | Start on port 8119 with the data directory `./config`; Swagger UI at `/swagger-ui.html` |
| `./mvnw test -Dtest=OpenApiSpecificationTest "-Dopenapi.update=true"` | Rewrite `openapi.json` after an intended API change (ADR 0027) |
| `pnpm dev` in `frontend/` | Frontend with hot reload; forwards `/api` to the backend on port 8119 |
| `pnpm check` in `frontend/` | Lint, format check and frontend tests |
| `pnpm format` in `frontend/` | Format the frontend sources |
| `docker build -t ghcr.io/stekhub/wardroom:latest .` then `docker compose up` | Build the image locally and start it with the reference Compose file |

- The quotes around `-D` arguments that contain a dot are needed in PowerShell, which otherwise splits the argument at the dot.
- `WARDROOM_LOG_LEVEL=DEBUG` shows NNTP commands and per-article decisions (ADR 0029).
- Shared technical code (data directory, database startup, logging helpers, API error handling) is in the `platform` module. Log untrusted text only through `LogSafe`, and protocol anomalies only through `ProtocolAnomalyLog`.
- Integration tests are annotated with `@IntegrationTest`.
- All `/api/**` endpoints except setup and login need a session and, when they change state, the CSRF token. In integration tests, `TestBrowser` behaves like a browser (cookies and token); a test that is not about login can send a request with `.with(user("owner"))` instead.
- Field validation failures are thrown as `FieldValidationException` (platform module) and answered as `400` with field and rule.
- A module that stores security-sensitive data implements `AccountCreationCleanup` of the `auth` module (ADR 0017).
- A module that talks to the NNTP server gets its settings from `NntpServers` of the `server` module, for one call at a time, and reports rejected credentials there. A new server is announced with the event `ServerCreated`.
- A module that stores data of a server implements `ServerRemovalCleanup` of the `server` module, so the data is deleted with the server.
- The activity of a group (spec 003) is kept by the group list refresh: `GroupRepository.upsert` stores the two baselines and `articles_per_day` in the statement that stores the group. The baselines never come from `newsgroup.high_watermark`, which the synchronization moves.
- The groups module owns subscriptions: `SubscriptionRepository` has the unread count and "mark all as read". Unsubscribing deletes the subscription only; `GroupRemoval` removes the articles in the background, a batch of whole threads at a time (ADR 0043). A group that is not subscribed and has locations is being removed, so no code stores locations for a group that is not subscribed, and a test that does so loses them at the next unsubscribe. In integration tests the removal runs in the thread that unsubscribed (`wardroom.group-removal.background=false`). The read state is `article_location.unread` (ADR 0038): an article without a location counts as read, and code that marks an article marks all its locations. A query that asks for unread locations builds the condition with `UnreadLocations` of the groups module, which writes it as `unread = 1`; with a bind value SQLite does not use the index of the unread locations. The unread count of the sidebar stops at 500 (ADR 0040) and reads the articles only for the kinds of ignore rules that exist. The `sync` module stores articles, locations and ranges (`SyncedArticleRepository`). It reads the subscribed groups through `SubscribedGroups` of the groups module and implements its `GroupSynchronization`; work that must not run while a group is synchronized goes through `withoutSynchronization`. Inside the `sync` module, `RangeLoadService` runs "load older" and jump to date; they wait for a synchronization with `whenGroupIsFree` and store their articles as read. So does a first synchronization (ADR 0039); `SyncedArticleRepository.storeOverviews` takes `arriveRead`, and a known article keeps its read state in a new location.
- Threads are built in the `articles` module (`ThreadService`). An article without a `thread_root_id` has no place yet; code that stores an article or fills in a stub leaves the column empty and calls `Threads.recomputeGroup` after its transaction. Code that deletes all articles of a group at once, as for a renumbered group, calls `ThreadRecomputation.forgetThreadsOfGroup` before and `threadArticlesWithoutPlace` after the deletion, in the same transaction; only the threads with an article in the group are rebuilt. Code that removes some threads of a group, as `GroupRemoval` does, calls `threadMembersOf`, deletes the locations, calls `forgetThreads`, deletes the articles and calls `threadArticlesWithoutPlace`. `recomputeAllThreads` is for the removal of a server. At the start, `ThreadStartup` threads every article without a place. The pure parts (`ThreadGraph`, `ReferencesParser`, `SubjectFallback`) have no database access. The subject fallback of a group reads every thread root of the group, in a write transaction; it is evaluated only for a group in which an article got its place.
- Ignore rules are in the `ignoring` module (spec 010, 022, 023): authors, threads, groups and words in subjects. A rule is a filter and changes no article. Lists and counts that leave out what the owner ignores build their conditions with `IgnoreFilters`; the thread list (`ThreadListRepository`), the unread counts (`SubscriptionRepository`) and the group list (`GroupRepository`) do. The subject words of an article are computed with `SubjectWords` of the `ignoring` module by the code that stores the article or fills in a stub; at the start, `SubjectWordsStartup` fills in the ones that are missing. Binary groups are found by name with `BinaryGroups` in the `groups` module. The author key of an article is computed with `AuthorKey` of the `articles` module by the code that stores the article or fills in a stub; at the start, `AuthorKeyStartup` fills in the keys that are missing.
- Posting is in the `posting` module (spec 009, 024). `ArticleComposer` builds the article and `FlowedText` its body; both are pure. The groups of a post come with the draft; `PostingService` checks them against the group list of the server and stores the post with the current group when it goes there, otherwise with the first subscribed group of the list, otherwise not at all. `PostingService` sends it with `NntpClient.post` on the interactive connection, once, stores it with `posted_from_newsgroup_id`, threads it with `Threads.threadArticle` and asks for a synchronization of every subscribed group of the post with `GroupSynchronization.synchronizeSoon`. A server can have a separate posting server (spec 002): then `NntpServers.postingServerSettings` returns its settings and the post goes there on a dedicated connection from `NntpConnector`; the pooled connections always lead to the host that is read from. A refusal of the server is a result (`NntpPostResult`), not an exception. An article the owner posted has no location until the synchronization finds it; code that looks for the articles of a group, or deletes articles without a location, has to think of these.
- Article content is fetched and cached by `ArticleContentService` in the `articles` module; `ArticleContentExtractor` takes the text out of an article and has no database access. Header values of overviews and of fetched articles are decoded with `NntpHeaderText`. The text of an article is never logged.
- The thread list, the thread page and "mark thread as read" are in `ThreadListService` and `ThreadListRepository` of the `articles` module. The cursor of the list is `ThreadCursor`. The list reads its pages from `thread_summary`, the stored threads of a group (ADR 0042), and applies the ignore rules while it reads. `ThreadSummaryRepository` computes the rows of threads again from the articles; it never changes a row in part. Code that changes the thread root, the date or the stub mark of articles runs the change through `ThreadSummaryRepository.changing`, as `ThreadRepository` does; code outside the `articles` module that adds, removes or renumbers locations calls `Threads.articlesChangedInGroup` in its transaction, as `SyncedArticleRepository` does. After every integration test, `TestThreadSummaries` compares the table with the articles; a test that stores articles and locations itself calls `TestThreadSummaries.rebuild`. The lowest 64-bit number stands for a missing date there; pass it to SQLite as a bind value.
- The full-text search (spec 016) is in the `articles` module: `SearchQuery` splits the query and makes every term a quoted string of the index, `SearchRepository` is the only place with SQL for the FTS5 table `article_search`, `SearchExcerpt` builds the excerpt parts. The index reads through the view `article_search_source`; triggers on `article` and `article_content` keep it up to date, and a migration that changes one of the two tables follows the rules in the data model. The query is never logged.
- Instance settings come from `Settings` of the `settings` module, read for every use.
- The update hint (spec 025) is in the `updates` module: `UpdateCheckSchedule` says when a check is due, `LatestReleaseClient` asks for the latest release and reads only its version, `UpdateCheckService` keeps the result in memory. `ReleaseVersion` is pure. The schedule is off in integration tests (`wardroom.update-check.automatic=false`); a test points `wardroom.update-check.latest-release-url` to `TestReleaseServer` and sets the running version with a `RunningVersion` test bean, as `UpdateTest` does. No test asks GitHub.
- For each released version, `UpgradeTest` in the `platform` module upgrades a database with the schema of that version (ADR 0004). A release adds its line there. After it applied migrations, `DatabaseMigrator` replaces the pooled connections: one that read the schema before fails once when its first statement deletes articles. The connections of the pool come through `LockWaitRecovery`: when a transaction cannot begin because the write lock was held longer than the busy timeout, the SQLite driver keeps "auto-commit is off" although no transaction is open, and without the correction every later transaction on that connection fails at its commit.
- The cache size limit (ADR 0023, ADR 0034) is cleaned by `CacheCleanup` in the `articles` module. It runs in the background at the start, after each synchronization run (`ArticleCache.cleanUpSoon`) and after the settings were saved (`CacheUse` of the `settings` module, which also gives the settings page the current use). The cached content of an article is its row in `article_content` (ADR 0041), not columns of `article`: an article has content when it has that row, the cleanup deletes the row, and the database deletes it with the article and keeps its `article_date`. A query that reads many articles does not join `article_content` unless it needs the text.
- A database transaction takes the write lock when it begins. Keep transactions short, and do not talk to the NNTP server inside one.
- Background refreshes and synchronizations are off in integration tests (`wardroom.group-list.automatic-refresh=false`, `wardroom.synchronization.automatic=false`, `wardroom.update-check.automatic=false`), and so is `synchronizeSoon`; a test that needs them switches them on with `@TestPropertySource`, as `GroupListAutomaticRefreshTest`, `SynchronizationAutomaticTest` and `PostingSynchronizationTest` do. A test synchronizes a group with `POST /api/groups/{id}/sync` or `SynchronizationSchedule.startRun()`.
- Integration tests start with `TestInstallation.loggedInOwner`, which empties the tables. A test that needs pooled NNTP connections with short timeouts imports `SynchronizationTestSupport.ShortTimeouts`.
- `WARDROOM_ENCRYPTION_KEY_FILE` names a key file outside the data directory (ADR 0025); in tests, pass it as `--WARDROOM_ENCRYPTION_KEY_FILE=...`.
- Secrets that must be read back are encrypted with `SecretCipher` of the `platform` module (ADR 0035). Every caller names a purpose, such as `nntp-password` or `totp-secret`; a value of one purpose cannot be decrypted as another. A module that stores such a secret checks `keyWasGenerated()` at the start, as `CredentialKeyStartup` and `TwoFactorKeyStartup` do.
- Login is in the `auth` module: `AccountService` checks the password and the second step, `LoginThrottle` keeps its state in the account row (spec 011), and `TwoFactorService` has the codes and recovery codes (spec 012). `Totp`, `Base32` and `RecoveryCodes` are pure. The time of the throttling and of the codes comes from the `InstantSource` bean, which a test replaces with a clock it controls, as `TwoFactorAuthenticationTest` does. Every login sets how long its session lasts (`AuthController`).
- A test that needs another NNTP connector than the application's (short timeouts, trust in the mock server's certificate) gets one from `TestNntpConnectors` and puts it in place with a `@Primary` test bean, as `ServerEndpointsTest` does.
- Frontend: API calls go through `api` in `src/api/client.ts`, which adds the CSRF token and handles ended sessions. Forms use `FormField` and `FormSelect`; settings sections are listed in `src/settings/sections.ts` and get their content in `src/routes.tsx`. The configured server comes from `useServers` in `src/server/serverState.ts`. The subscribed groups come from `useSubscriptions` in `src/groups/subscriptionState.ts`; subscribing and unsubscribing go through `SubscribeToggle`. Article text is drawn with `ArticleText` and loaded with `ArticleContent` in `src/articles`; the choice "Fixed width" is kept by `fixedWidth.ts` there; the rules for quotes, links and flowed text are pure functions in `src/articles/textRules.ts`. Article text is untrusted and only ever put into the page as text. The discussion view is in `src/threads`: `ThreadList` and `ThreadCards` for the cards of a group, `ThreadArticles` for the thread page, `threadState.ts` for the list query and for showing read state in loaded lists without asking again. A loaded thread list is never refetched on its own. The date view of a group is `DateView`; the day in its address is read with `endOfDay` in `src/groups/days.ts`, because the view shows the group up to that day (ADR 0033). Ignoring and its toast with "Undo" go through `useIgnoring` in `src/ignoring/ignoreState.ts`, which asks for the thread lists and the unread counts again after a rule changed. Posting is in `src/posting`: `ArticleEditor` for a new discussion and a reply, `GroupsField` for the groups of the post and "Follow-ups to" (spec 024), `IdentityForm` for the posting identity, and the rules for quoting and the starting groups of a reply as pure functions in `quoting.ts`. A step that takes an open editor away without a change of page, such as collapsing its article or selecting another one, goes through `afterDraft` in `draftGuard.ts`, so a changed draft is asked about first. The content of an article that is loaded for display is read with `useLoadedContent` in `src/articles/contentState.ts`. Group icons are drawn with `GroupIcon`; a change of the tables in Group Icons is also made in `src/groups/groupIconTable.ts`. The backend sends `null` where the generated types say that a field is absent. Tests mock the backend with the helpers in `src/test/backend.ts`.
- Other modules talk NNTP only through `NntpConnections` (pooled connections with connection limit, circuit breaker and retries) and `NntpConnector` (one dedicated connection, for the connection test). New NNTP commands are added to `NntpClient`.
- The mock NNTP server is `MockNntpServer` in `src/test/java/.../nntp/mock`; answers and faults are scripted with `MockReply`. Fixtures are in `src/test/resources/nntp` and keep their bytes.
- The shell tool removes one backslash of two in a here-document. Write files that contain backslashes with the file tool.
- To try the built jar by hand without touching real data: `java -jar target/wardroom-*.jar --server.port=8129 --wardroom.data-dir=<scratch directory>`. With another property name the application uses `/config`.
- The build writes the license notices of all frontend packages into `licenses/third-party-licenses.txt` (`frontend/licenseNotices.ts`). A package that only reaches the stylesheet through `@import` in `src/index.css` is added to the list in `vite.config.ts`.
- A release is made by pushing a tag `vX.Y.Z` whose version matches `pom.xml`; the workflow `release.yml` publishes the image for amd64 and arm64. The steps are in `CONTRIBUTING.md`.
- The theme is the class `dark` on the root element. `public/theme.js` sets it before the page is drawn; `src/theme/themeState.ts` keeps it in sync and stores the choice of the section "Preferences" in `localStorage`. The logo is drawn with `HeaderLogo` and `LogoMark` from `src/theme/WardroomLogo.tsx`, which pick the variant of the theme.
- The update hint is in `src/updates`: `useAvailableVersion` in `updateState.ts` and `UpdateDot`. Keyboard shortcuts (spec 014) are in `src/keyboard`: `useShortcuts` calls a handler for a key and ignores keys in fields, open dialogs and menus and with modifier keys; `useNextUnread` goes to the next thread or group with unread articles; the setting is read with `useKeyboardShortcutsEnabled`. The thread cards and `ThreadArticles` handle the keys of their view. The thread page opens at an article with `?article=`, and the list it came from is in the location state (`ThreadPageState`).
- Accessibility and narrow screens (spec 015): a button with icon and label that may shrink to its icon below 768 pixels is a `LabelledIconButton`. `src/shell/pageFocus.ts` moves the focus to the main heading after a change of page and closes the mobile menu; every page has `SkipLink` first and a main area with the ID `MAIN_CONTENT_ID`. The outline of fields uses the token `--field-border`. The instance settings are read and saved with `useSettings` and `useSaveSettings` in `src/settings/settingsState.ts`; a section sends only what it changed.
- The top bar with the search field is part of `AppShell`; the field is `SearchField` and the results page `SearchPage`, with the query in `src/search/searchState.ts`. `useSearchPlace` there says whether a page has the field and which group it searches; a new page of a group under `/groups/:groupId/` gets the field without a change.
- The classic view (spec 019) is in `src/classic`: `ClassicThreads` draws the tree grid and the selected article. The article is drawn into the element that `GroupView` provides through `ArticlePaneSlot`, so it stands beside or below the header of the group and the list. `ClassicSplit` in `src/classic` is the movable split between them, Wardroom's own code. The layout comes from `useClassicLayout` and `useThreadTable` in `src/view/viewSetting.ts`: with the article below the list in a wide window, the rows are a table with columns. `ThreadRows` picks it or the cards for a thread list, by `useClassicView` in `src/view/viewSetting.ts`. A thread that is shown, its buttons and its notes are shared with the thread page through `useOpenThread` in `src/threads/openThread.ts` and `ThreadParts.tsx`; the article pane is `ThreadArticles` with `single`. In the classic view the loaded thread is kept current when an article is read, so the rows follow.
- shadcn/ui components are added with `pnpm dlx shadcn@latest add <name>` in `frontend/`.
- Without a pnpm of your own, use the one the build downloaded: `target/node/pnpm.cmd` on Windows, `target/node/pnpm` elsewhere.
