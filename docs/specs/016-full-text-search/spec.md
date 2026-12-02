# 016. Full-text search

- Status: Accepted
- Date: 2026-11-23
- Related: [ADR 0013](../../architecture/decisions/0013-synchronization-and-caching.md), [ADR 0023](../../architecture/decisions/0023-cache-size-limit.md), [spec 007](../007-article-reading/spec.md), [spec 010](../010-ignoring/spec.md), [spec 014](../014-next-unread-and-mark-as-unread/spec.md)
- Changes when accepted: the layout in the UI concept (a top bar)

## Scope

A search over the cached articles of one subscribed group or of all of them, by words in the subject, the author and the text. Step 22 of the [implementation plan](../../implementation-plan.md).

## Decisions

Decided by the owner on 2026-11-23:

1. One search over all cached articles, not limited to one group, with the results on a new page.
2. Only what is cached is searched; no content is fetched in advance. The text of an article is found once it was opened; the subject and author of every synchronized article.
3. All words must match; a phrase can be put in quotes. No other operators.
4. Results are ordered by best match.
5. The search field is in a top bar of every page.
6. The results are a simple list of articles. Each shows the subject, the author, the group and the date, and opens its thread at that article. More results are loaded like the thread list.

Added by the owner on 2026-11-24:

7. A line above the results says what is searched, so a missing result is not taken for a broken search.

Changed by the owner on 2026-11-29, in place of decisions 1 and 5:

8. On a page of a group, the field searches that group. It shows the group name as a label; removing the label searches all groups.
9. The label comes back with every group that is entered. Nothing is remembered.
10. Only the pages of a group and the results page have the search field. The other pages, such as "Discover groups" and the settings, have none.
11. The results page says where was searched and, after a search in one group, offers the search in all groups. Its field keeps the group that was searched.
12. The cards of a search in one group leave out the group name.
13. The line on what is searched (decision 7) is removed. The page without results still says that only opened articles are searched by their text.

## Details added by the AI assistant

Open to a veto by the owner:

1. Each result shows a short excerpt around the words found, with these words in bold. When only the subject or the author matched, the excerpt is the start of the text, as on the cards; without cached text there is none.
2. A match in the subject counts more than one in the author, and that more than one in the text.
3. Upper and lower case and accents do not matter: "cafe" finds "Café".
4. The top bar also holds the menu button on narrow screens, which today has a row of its own.
5. A query has at most 200 characters and 10 words or phrases.
6. Unread results are bold, as on the cards.

## User stories

- As the owner, I find the thread where someone explained something, even when I only remember a few words.
- As the owner, I find all articles of an author in my groups.

## Functional requirements

- The top bar is above the main area. On the pages of a group (the thread list, the date view, the thread page and the page for a new discussion) and on the results page it holds the search field, at most 768 pixels wide, centered like the content. On the other pages there is no field; on a narrow screen the top bar then holds only the menu button, and on a wide screen it is not there.
- On a page of a group the field holds a label with the group name, and the placeholder "Search in this group". The label takes at most 40 percent of the field; a longer name is cut, and the full name is in its tooltip and in the name of the field, "Search in" and the group name.
- The button "Search all groups instead" on the label removes it, and so does Backspace in the empty field. The field is then named "Search all groups", which is also its placeholder.
- The label is back when the owner enters another group, or leaves the pages of the group and returns.
- Enter in the field opens the results page: `/search?q=...&group=...` for a search in a group, `/search?q=...` for all groups. The query and the group are part of the address, so back and bookmarks work.
- On the results page the field shows the query, and the label of the group that was searched.
- A query is split into words and phrases in quotes. A quote without its end counts as ending with the query.
- An article matches when every word and phrase is found in its subject, its author or its text. Words match whole words, not parts of words.
- Results contain non-stub articles that are located in a subscribed group, without the authors and threads the owner ignores (spec 010) and without the threads that an ignored word in the subject hides in the group the result names ([spec 023](../023-ignored-subject-words/spec.md)).
- Each result shows the subject, the author with the author icon, the group, the date, the excerpt and the unread state. A click opens the thread at that article (`?article=`, [spec 014](../014-next-unread-and-mark-as-unread/spec.md)).
- A search in a group finds only the articles located in that group. A result names that group and opens there; the ignored subject words are those of that group.
- In a search of all groups, a crossposted article is shown once, with the first subscribed group by name where it is located.
- The cards of a search in one group do not show the group.
- The page loads 50 results; more are loaded at the end of the list, as in the thread list.
- Above the results, where was searched: "Results in all subscribed groups.", or "Results in" and the group name with the link "Search all groups", which opens the same query for all groups.
- Without results, the page says so and that only opened articles are searched by their text.
- Opening the results page marks nothing as read.

## API contracts

| Method and path | Request | Responses |
|---|---|---|
| `GET /api/search` | `q` (the query), `groupId` (optional: only this subscribed group), `cursor`, `limit` (default 50, max 100) | `200` page of results; `400` empty or too long query, or `groupId` is not a subscribed group |

**Page of results**

```json
{
  "results": [
    {
      "articleId": 4711,
      "groupId": 12,
      "groupName": "comp.lang.java.programmer",
      "threadArticleId": 4600,
      "subject": "Generics and erasure",
      "author": "Jane Doe <jane@example.com>",
      "authorKey": "jane@example.com",
      "date": 1079259720000,
      "unread": true,
      "excerpt": [
        { "text": "...the type is ", "match": false },
        { "text": "erased", "match": true },
        { "text": " at compile time...", "match": false }
      ]
    }
  ],
  "nextCursor": "..."
}
```

- `excerpt` is `null` when there is no cached text. The frontend draws each part as text and the parts with `match` in bold.
- `threadArticleId` is the ID the thread page is opened with, as in the thread cards.
- `date` is in UTC milliseconds, as in the thread cards; `null` when it cannot be read.
- A query in which no word has a letter or a digit is answered with `200` and no results.

## Technical design

- An FTS5 table `article_search` of SQLite indexes `subject` and `from` of `article` and `body_text` of `article_content` ([ADR 0041](../../architecture/decisions/0041-article-content-in-its-own-table.md)), as an external-content table, so the text is not stored twice. Triggers keep it up to date when an article is stored, its content is fetched or emptied by the cache cleanup (`CacheRepository.clearContent`), or it is deleted.
- Tokenizer `unicode61` with `remove_diacritics 2`.
- The backend turns the query into an FTS5 expression of quoted strings only, so no input is read as an FTS5 operator.
- Order: `bm25` with the weights 3 for the subject, 2 for the author and 1 for the text.
- The excerpt comes from the FTS5 function `snippet` with markers that cannot appear in text; the backend splits it into parts and removes the markers.
- The cursor is the position in the ordered result, as a number. Results may move when a synchronization adds articles between two pages; this is accepted.
- The search table and its shadow tables are left out of the jOOQ code generation; the search query is written as SQL in one repository of the `articles` module.
- The index is part of the database, so it counts in the cache size (ADR 0023) without a change there.

## Data model changes

- New FTS5 table `article_search` with the columns `subject`, `from` and `body_text`. Its external content is the view `article_search_source` over `article` and `article_content`.
- Triggers on `article` and on `article_content` for insert, update of these columns and delete.
- The migration builds the index for the articles that exist.

## Error handling

| Situation | Behavior |
|---|---|
| Empty query, or more than 200 characters or 10 words | `400`; the field says why |
| `groupId` is not a subscribed group | `400` on the field `groupId`; the results page shows the message |
| The group of a page is not subscribed or not known yet | The field has no label and searches all groups |
| No results | The page says so and explains that only opened articles are searched by their text |

## Security considerations

- The query never reaches SQLite as an FTS5 expression of its own; every word is a quoted string.
- Excerpts and subjects are untrusted text and are drawn as text, never as HTML.
- The query is not logged.

## Testing requirements

- Matches in subject, author and text; all words must match; phrases; a quote without its end; case and accents.
- Order: a match in the subject before one in the text.
- Ignored authors and threads, stubs, unsubscribed groups and articles without location are left out; a crosspost appears once.
- The index follows when content is fetched, emptied by the cache cleanup and deleted with a group.
- Characters that are FTS5 operators (`"`, `*`, `:`, `(`, `NEAR`, `AND`) are searched as text and do not cause an error.
- The excerpt parts and their `match` flags.
- Paging with the cursor.
- A search in a group: only its articles, a crosspost in each of its groups, the ignored subject words of that group, and a group that is not subscribed is refused.
- Frontend: the field with the label on a page of a group; removing the label with its button and with Backspace; the label is back in another group; no field on the other pages; the results page names the group, offers all groups and leaves the group out of the cards.
- Frontend: Enter opens `/search?q=`; results drawn as text with bold matches; a click opens the thread at the article; loading more; the empty page.

## Implementation tasks

1. Migration with the FTS5 table, triggers and the first index; leave it out of jOOQ.
2. Query parser and search repository.
3. `GET /api/search`.
4. Top bar with the search field.
5. Results page.
6. Update the UI concept and the user guide.

## Changes

- 2026-11-29, by the owner: the line "Searches the text of the articles you have opened, and the subject and author of all articles." is removed from the results page (decision 13). Decision 7 no longer applies.
- 2026-11-29, by the owner: the search starts in the group of the page, with a label that can be removed to search all groups; only the pages of a group and the results page have the field; `groupId` in the API (decisions 8 to 12). Decisions 1 and 5 no longer apply as written.
- 2026-11-27, during implementation, by the AI assistant and open to a veto: `date` is in UTC milliseconds like every other date of the API (the example had an ISO 8601 text); threads hidden by an ignored subject word are left out, as the notes of step 21 asked; a query without a letter or digit finds nothing instead of being refused.
