# UI Concept

The layout and interaction rules shared by all feature specifications. Each specification details its own views. Components and styling follow [ADR 0007](../architecture/decisions/0007-frontend-stack.md).

## Layout

```text
┌──────────────────────┬───────────────────────────────────────────────┐
│ Wardroom          ⚙  │  [🔍 [comp.lang.java.programmer ×] Search…  ] │
│ [🔍 Discover groups] │  comp.lang.java.programmer          ★  ⟳  ✓✓  │
│ [📰 Newest]          │  [Newest] [Latest activity] [Most discussed]  │
│──────────────────────│ ┌───────────────────────────────────────────┐ │
│ comp.lang.java…   12 │ │ Subject of the thread                     │ │
│ de.comp.lang.ja…   3 │ │ Author · 2 h ago · 14 messages · ● 3 new  │ │
│ alt.folklore.c…  ⚠   │ │ Excerpt of the first article…             │ │
│ sci.space (removed)  │ └───────────────────────────────────────────┘ │
│                      │ ┌───────────────────────────────────────────┐ │
│                      │ │ …                                         │ │
└──────────────────────┴───────────────────────────────────────────────┘
```

**Sidebar** (always visible once logged in and a server is configured)

- Header: the logo, small, next to the application name, and a settings button.
- The buttons "Discover groups" and "Newest" at the top, in this order ([spec 021](../specs/021-newest-articles/spec.md)).
- The subscribed groups, alphabetically. Each entry shows the group icon, the group name and its unread count, as "500+" above 500.
- A group name that does not fit is shortened at its start, where it says the least: the parts before the last one are cut to their first letter, one at a time from the left, until the name fits. `comp.lang.javascript.frameworks` becomes `c.lang.javascript.frameworks`, then `c.l.javascript.frameworks`. The last part is never shortened; a name that still does not fit is cut at its end with an ellipsis. The full name is the tooltip and what a screen reader reads. A wider sidebar shows more of the name again. Only the sidebar shortens names. Two names can look the same when shortened; the icon and the tooltip tell them apart. (Decided by the owner on 2026-12-03; before, a long name was only cut at its end.)
- Status icons on an entry: synchronization running, last synchronization failed, removed from the server.
- With more groups than fit, the list scrolls. A thin scrollbar is shown while the pointer or the keyboard focus is in the sidebar.

**Top bar** (above the main area, [spec 016](../specs/016-full-text-search/spec.md))

- On the pages of a group and on the search results it holds the search field, at most 768 pixels wide and centered like the content. Enter opens the search results.
- On a page of a group the field searches that group and shows its name as a label. The "×" on the label, or Backspace in the empty field, removes it; the field then searches all groups. The label is back in the next group.
- The other pages, such as "Discover groups" and the settings, have no search field, and on a wide screen no top bar.
- On a narrow screen it also holds the button that opens the menu.

**Main area** shows one of the views below.

## Views

| View | Path | Content |
|---|---|---|
| Group | `/groups/{id}`, `/groups/{id}?until=2015-01-01` | Header with large group icon, group name, subscribe toggle, refresh, mark all as read, jump to date; sort tabs (newest, latest activity (default), most discussed); thread cards ([spec 008](../specs/008-discussion-view/spec.md)). In the classic view: the list of the threads as a tree under a compact header of the group (small icon, name, buttons as icons, the sort order as a menu), and the selected article, left-aligned. List and article scroll on their own and use the full height; the line between them can be dragged. With the article beside the list, there are three columns, and each row has the author icon and two lines: the subject, and below it author, date and replies. A closed thread with replies shows its number of unread articles. With the article below the list, the list is a table with the columns Subject, Author (with the author icon), Date, Unread and Replies; a click on the header "Date" or "Replies" sorts by it, a second click turns the order, a third removes it. Narrower than 1100 pixels, the article is below the list and the rows have two lines ([spec 019](../specs/019-classic-view/spec.md)) |
| Thread | `/groups/{id}/threads/{articleId}` | The thread with nested replies, replacing the thread list. Back returns to the list at the same scroll position. In the classic view the address shows the group with the thread open in the tree and the article selected The editor of a reply and of a new discussion has a field "Newsgroup" above the subject with the groups of the post, each with a remove button; typing in it suggests groups to add. With more than one group, "Follow-ups to" is shown ([spec 024](../specs/024-groups-of-a-post/spec.md)) |
| Newest | `/newest` | The articles of all subscribed groups as cards, single articles by their date, the newest first: subject, author, group, date and an excerpt; unread ones bold. A card opens the thread at that article. It is the start page when a group is subscribed; otherwise the start page is the discover view ([spec 021](../specs/021-newest-articles/spec.md)) |
| Discover | `/discover` | Search box, order (by name or by activity) and paged group list; each row shows group icon, name, description, activity, badges, "Ignore group" and the subscribe toggle. Binary groups and ignored groups are left out. Below the list, a paging row: "First", "Previous", a field for the page number, "Next", "Last" ([spec 022](../specs/022-group-list-filters-and-paging/spec.md)) |
| Search results | `/search?q=...`, with `&group=...` for one group | Where was searched, with the link "Search all groups" after a search in one group, and the articles found as cards, the best match first: subject, author, group, date and an excerpt with the words found in bold. A card opens the thread at that article ([spec 016](../specs/016-full-text-search/spec.md)) |
| Settings | `/settings/{section}` | Section navigation and one section at a time; see [Settings page](#settings-page) |

- Every view has its own URL, so the browser's back button and bookmarks work.
- Without a session the login page is shown; without an account or without a server the first-run wizard ([spec 001](../specs/001-user-authentication/spec.md), [spec 002](../specs/002-nntp-server-configuration/spec.md)). These pages are shown without the sidebar, with the logo above the card.

## Visual design

Wardroom aims for a modern, clean look comparable to current web applications.

- **Components:** shadcn/ui throughout, with one set of design tokens (colors, radii, spacing) defined once in Tailwind. One accent color; everything else neutral.
- **Themes:** a light and a dark theme, chosen in the section "Preferences" as Light, Dark or System; System is the default and follows the setting of the operating system ([spec 013](../specs/013-dark-theme/spec.md)). Every color comes from the tokens, which are defined once for each theme. The accent color is the blue of the logo in the light theme and the light blue of the dark logo in the dark theme. Hints that need attention use the token `warning`. The QR code of two-factor authentication stays dark on white in both themes.
- **Typography:** Inter, bundled with the application (no font is loaded from elsewhere). Article text uses a comfortable line length: the thread page's content column is at most 768 px wide.
- **Content width:** the discover view, the group view and the thread page show their content in one column of at most 768 px, centered in the area next to the sidebar. The column keeps its width when the sidebar is collapsed. The settings page is not centered.
- **Surfaces:** cards with rounded corners, a light border and a soft shadow on hover; generous whitespace.
- **Logo:** the files in `assets/logo/`. The application uses the variant of the theme. The favicon is the logo centered on a square canvas, in the variant of the setting of the operating system, because browsers draw it next to their own tabs.
- **Icons:** Lucide everywhere. Icon-only buttons have a tooltip and an accessible label.
- **Loading:** skeleton placeholders in the shape of the content instead of spinners.
- **Motion:** short transitions (150–200 ms) for collapsing, expanding and page changes; disabled when the browser asks for reduced motion.
- **Confirmations:** a short toast after actions the owner took, for example "Settings saved". Errors from background work stay status icons (see Feedback).
- **Accessibility:** WCAG 2.2 AA contrast, every action reachable by keyboard, visible focus rings.
- **Keyboard shortcuts:** single keys for reading in the group view and on the thread page: `N` next unread, `Space`, `J`, `K`, `R`, `C` and `?` for the list of keys ([spec 014](../specs/014-next-unread-and-mark-as-unread/spec.md)). They do nothing in a field, in an open dialog or menu, or with a modifier key held, and the section "Preferences" turns them off.

## First-run wizard

A full-page, centered card without the sidebar, with a step indicator: **1 Account · 2 Server**.

1. **Account:** username and password, entered twice ([spec 001](../specs/001-user-authentication/spec.md)). Completing the step creates the account and logs in.
2. **Server:** the server form with connection test ([spec 002](../specs/002-nntp-server-configuration/spec.md)). This step cannot be skipped, because Wardroom is unusable without a server.

- The server form ends with the checkbox "Use a separate server for posting", off by default. When it is on, a group "Posting server" appears below it with host, port, TLS mode and the checkbox "Use the same login as for reading", on by default. When that one is off, authentication, username and password of the posting server appear. The form is the same in the wizard and on the settings page.

- After step 2, Wardroom opens the discover view, where the group list is being fetched.
- The account cannot be changed from step 2, because it already exists. If the browser is closed after step 1, the next login continues with step 2.

## Settings page

Opened with the settings button in the sidebar header. A section navigation on the left lists each section with its icon; the selected section is shown on the right and is part of the URL.

| Section | Icon (Lucide) | Content |
|---|---|---|
| Server | `server` | Server form with the optional posting server, connection test, removal ([spec 002](../specs/002-nntp-server-configuration/spec.md)) |
| Synchronization | `refresh-cw` | Intervals, depth, cache size limit with its switch, and current use ([spec 005](../specs/005-article-synchronization/spec.md)) |
| Posting identity | `id-card` | Display name, email address, signature ([spec 009](../specs/009-article-posting/spec.md)) |
| Ignored | `eye-off` | "Hide binary groups", on by default, with a save button ([spec 022](../specs/022-group-list-filters-and-paging/spec.md)); ignored authors and threads ([spec 010](../specs/010-ignoring/spec.md)), ignored groups (spec 022) and ignored words in subjects with a form to add one ([spec 023](../specs/023-ignored-subject-words/spec.md)) |
| Preferences | `sliders-horizontal` | Theme: Light, Dark or System ([spec 013](../specs/013-dark-theme/spec.md)); View of a group: Cards or Classic, each with a line that says what it does and, for Classic, that it is only for wide screens; under Classic and set in, Reading pane of the classic view: On the right or At the bottom ([spec 019](../specs/019-classic-view/spec.md)); "Keyboard shortcuts", on by default, with the list of keys ([spec 014](../specs/014-next-unread-and-mark-as-unread/spec.md)). Stored in this browser; takes effect at once, without a save button |
| Account | `key-round` | Password change ([spec 001](../specs/001-user-authentication/spec.md)); below it, two-factor authentication ([spec 012](../specs/012-two-factor-authentication/spec.md)) |
| About | `info` | Logo and version ("Development build" without version information, from `GET /api/about`); when a newer version is released, the line "Wardroom {version} is available." with "Release notes" and "Dismiss", and a small dot on "About" and on the settings button of the sidebar ([spec 025](../specs/025-update-hint/spec.md)); the checkbox "Check for new versions" with its save button; the license with links to `LICENSE` and the additional terms; links to the source code, the user guide, "How to update" and the issues of the repository, each in a new tab ([ADR 0011](../architecture/decisions/0011-licensing.md)) |
| Log out | `log-out` | An action at the end of the navigation, not a section |

- Each section has its own save button, enabled once something has changed; saving shows a toast. "Preferences" has none, because its settings stay in the browser and take effect at once.
- Sections added by later specifications appear in this navigation.

## Group icons

Every group has a round icon derived from its name and description: small in the sidebar and discover rows, large in the group header. The rules and the keyword table are in [Group Icons](group-icons.md).

## Author icons

Usenet has no profile pictures. Every author gets a round icon instead: the Lucide `user` symbol on a colored circle, with both colors derived from the author, so the same person always looks the same in every group and thread.

- **Key:** the email address from `From`, lowercased and trimmed; without an address, the display name. The backend computes it and returns it with each card and article ([spec 008](../specs/008-discussion-view/spec.md)).
- **Hash:** 32-bit FNV-1a over the key's UTF-8 bytes, as for group icons.
- **Circle color:** hue `hash mod 360`, saturation 55 %, lightness 42 %.
- **Symbol color:** hue `(hash >>> 16) mod 360`, saturation 70 %, lightness 90 %.
- The fixed lightness values keep the symbol readable on every circle; two authors may look alike, which is acceptable because the name is always shown next to the icon.
- **Sizes:** 24 px on thread cards, 32 px next to each article on the thread page.
- **Stubs** have no known author and get a gray circle with the same symbol.
- The colors are computed in the frontend from the key; no color is stored.

## Interaction rules

**Subscribe toggle**

- One icon button with two states, used in the group header and in every discover row: an outlined plus when not subscribed, a filled star when subscribed. It has a tooltip and an accessible label.
- Subscribing takes one click, without a dialog. The icon changes immediately and the group appears in the sidebar with a running-synchronization icon.
- Unsubscribing asks for confirmation, because it deletes the group's cached articles and read state.

**Dialogs**

- Confirmation dialogs are used only for actions that delete data: unsubscribing, removing the server.

**Feedback**

- Background work (synchronization, group list refresh) shows a running indicator where its result appears; it never blocks the UI.
- Errors from background work are shown as status icons with an explanation on hover or click, not as pop-ups.

## Narrow screens and accessibility

[spec 015](../specs/015-accessibility-and-mobile-fixes/spec.md); the checks are in the [accessibility checklist](../accessibility-checklist.md).

- **Below 768 pixels** the mobile layout applies. The groups are shown as cards, also when the classic view is chosen. The sidebar is a menu that opens over the page with a button in the top bar, and closes after a group or another page was chosen, or with the button "Close the menu" at its top.
- **Buttons with icon and label** in the group header, the thread page header and the paging row of the group list show only their icon there, with a tooltip. The label stays for screen readers.
- **"Skip to content"** is the first element of every page. It is shown while it has the focus.
- **After a change of page** the focus is on the main heading of the new page; after a change of the settings section, on the heading of the section.
- **The sidebar and the main area** are landmarks. Every page has one main heading.
- **On the thread page** every article says its level to screen readers.
- **Status messages:** toasts, and the start and the end of a synchronization, are announced without moving the focus.
- **Fields, checkboxes and radio buttons** have an outline with a contrast of 3:1 in both themes.

## Not in the MVP

- **Other languages.** The UI is in English only.
