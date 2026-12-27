# 021. Newest articles

- Status: Accepted (2026-12-11)
- Date: 2026-11-23
- Related: [spec 008](../008-discussion-view/spec.md), [spec 010](../010-ignoring/spec.md), [spec 014](../014-next-unread-and-mark-as-unread/spec.md)
- Changed with it: "Layout" and "Views" in the UI concept; the start page

## Scope

One page with the newest articles of all subscribed groups, which becomes the start page. Step 28 of the [implementation plan](../../implementation-plan.md), for release 1.2.0.

## Decisions

Decided by the owner on 2026-11-23:

1. One page with the newest articles of all subscribed groups, as single articles that open their thread.
2. Read and unread articles are shown, unread ones marked; ignored ones are left out.
3. The page is the start page after login.

## Details added by the AI assistant

Open to a veto by the owner:

1. "Newest" is by the `Date` of the article. Articles without a date, or dated more than a day in the future, are left out, so a wrong date cannot keep an article at the top.
2. Articles stored by "load older" and jump to date are part of the page only by their date, so they appear far down.
3. Without subscriptions, the start page stays the discover view.
4. "Newest" is in the sidebar above "Discover groups". Changed by the owner on 2026-12-12: it is below "Discover groups".

## User stories

- As the owner, I see at a glance what was written in my groups since I last looked.

## Functional requirements

- The page `/newest` lists articles of the subscribed groups, newest first, 50 at a time, loading more at the end.
- Each entry shows the subject, the author with the author icon, the group, the date, the excerpt if cached and the unread state; unread entries are bold.
- A click opens the thread at the article (`?article=`, spec 014). Opening the page marks nothing as read.
- Stubs, ignored authors and threads, and own articles that wait for their location are left out. A crosspost appears once, with the first subscribed group by name where it is located.
- `/` opens `/newest` when a group is subscribed, else `/discover`.

## API contracts

| Method and path | Request | Responses |
|---|---|---|
| `GET /api/newest` | `cursor`, `limit` (default 50, max 100) | `200` page of articles |

- The page has `items` and `nextCursor`, which is `null` on the last page.
- An entry has `articleId`, `groupId`, `groupName`, `threadArticleId` (what the thread page is opened with), `subject`, `author`, `authorKey`, `date`, `unread` and `excerpt`. The excerpt is plain text, the first 200 characters as on a thread card, or `null` without cached text. These are the fields of a search result ([spec 016](../016-full-text-search/spec.md)) with another excerpt.
- `400` with the field for a `limit` outside 1 to 100 and for a `cursor` that is none of this list.

## Technical design

- The query uses the index on `article.date`, joins the locations of subscribed groups and applies `IgnoreFilters`. The cursor is the date and the article ID.

## Data model changes

No table changes. The index `article_date` on `article.date` is added; see "Changes during implementation".

## Error handling

None beyond the usual: an empty page says that the subscribed groups have no articles yet.

## Security considerations

None beyond spec 007: subjects and excerpts are drawn as text.

## Testing requirements

- Order by date; undated and far-future articles left out; paging.
- Ignored authors and threads, stubs, unsubscribed groups and own waiting articles left out; a crosspost appears once.
- `/` leads to `/newest` with subscriptions and to `/discover` without.
- Frontend: the page, the click to the article, loading more.

## Changes during implementation

2026-12-11, by the AI assistant, open to a veto:

- **The status was set to "Accepted"** when the owner asked for the step. The details by the AI assistant were built as written, except the fourth: the owner put "Newest" below "Discover groups" on 2026-12-12.
- **The fields of an entry are written out** under "API contracts". The spec named the entry of a bookmark, which does not exist yet; bookmarks are the next step.
- **Ignored words in subjects are left out too** ([spec 023](../023-ignored-subject-words/spec.md)), which is newer than this spec. It works as in the search: an article is left out when its thread is hidden in the list of the group the entry names.
- **The index was needed.** No index on the date of all articles existed; the partial one for cached content went away with [ADR 0041](../../architecture/decisions/0041-article-content-in-its-own-table.md). The query walks the new index from the newest date on and stops when it has its page; a test reads from the database that it does not sort the articles. The upgrade builds the index once, which takes a moment with millions of articles.
- **"More than a day in the future"** is counted from the time of the request.
- **The list is asked for again each time the page is opened,** because it is there to show what is new. Until the answer comes, it is shown as it was left, so going back from a thread keeps the place, and an article that was read there is no longer bold.
- **Without a subscribed group** the page `/newest` says so and links to the discover view. The start page does not lead there in this case, as decided.
- **The heading of the page is "Newest articles",** the sidebar entry "Newest" with a newspaper icon. The button at the end of the list is "Show older articles"; the next page also loads when the end scrolls into view, as in the thread list.
- **The card of an entry is the card of a search result,** now one shared component.
- **Not part of the page,** because the spec asks for neither: the search field of the top bar, and keyboard shortcuts for the entries.

## Implementation tasks

1. `GET /api/newest` with the index if needed.
2. Page, sidebar entry and start page.
3. Update the UI concept and the user guide.
