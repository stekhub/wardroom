# 0041. Article content in its own table

- Status: Accepted
- Date: 2026-12-02
- Supersedes: the content columns of `article` in [ADR 0012](0012-data-model.md); the partial index on `article(date)` in [ADR 0023](0023-cache-size-limit.md)

## Context

ADR 0012 stores the cached content of an article (header block, text, flags) in the row of the article. SQLite keeps a row in one piece. So every query that reads only the subject, the date or the thread of many articles also has to pass the text of the articles that were opened once. Fewer articles fit in a page, and columns that were added after the text lie behind it.

Measured with generated data: a group of 200,000 articles in a database of 500,000, with a warm file cache. The two queries are simplified forms of the thread list and of the ignore filter; neither reads the text.

| Articles with cached content | Content in the article row | Content in its own table |
|---|---|---|
| None | 0.34 s and 0.30 s | 0.38 s and 0.36 s |
| 5 % | 0.57 s and 0.57 s | 0.40 s and 0.37 s |
| 30 % | 0.80 s and 0.90 s | 0.38 s and 0.35 s |
| All | 1.08 s and 1.87 s | 0.36 s and 0.37 s |

The times differ by about 0.15 s between runs. The database has the same size with both layouts.

The same table with the text columns last was measured too. It helps the second query a little and the first not at all, so the cost is the size of the rows, not the order of the columns.

The change is made before release 1.0, because the migration moves all cached text and takes longer the larger a database is.

## Decision

- The cached content of an article is a row of the new table `article_content`, with the article ID as its key. The row exists while the content is cached.
- `article` loses the columns `raw_headers`, `body_text`, `body_flowed`, `body_delsp`, `body_truncated`, `omitted_parts` and `content_fetched_at`. It keeps `content_unavailable_at`, which belongs to an article *without* content.
- **Has an article content?** It has, when it has a row in `article_content`. Nothing else says so.
- **The cache size limit** deletes rows of `article_content` (ADR 0023).
- **Deleting an article** deletes its content: a trigger on `article` does it before the article goes. The foreign key of `article_content` has no cascade of its own, so without the trigger the database refuses to delete the article and nothing is lost silently.
- **The date for the cleanup.** `article_content` has the column `article_date`, a copy of the date of its article, with an index on `(article_date, article_id)`. It replaces the partial index of ADR 0023, which cannot reach over two tables. The database keeps the copy with two triggers: when content is stored, and when the date of an article changes. The application never writes it.
- **The search index** `article_search` reads its three columns through the view `article_search_source`, which joins `article` and `article_content`. It stays an external-content table, so the text is still stored once. Triggers on both tables keep it up to date.

The migration:

1. copies the content of every article that has `content_fetched_at` to `article_content`;
2. sets the rows of `article` aside, empties the table, drops the seven columns and writes the rows again, one after the other;
3. builds the search index again.

Step 2 is needed for the gain. Dropping the columns alone leaves every row where it is, with the space of its text empty around it; measured, reading many articles was then slower than before the migration. The table is emptied and not dropped, because a table that other tables point to cannot be dropped in a migration: with foreign keys on, SQLite counts every row that pointed to it as a broken reference.

## Consequences

- Queries that read the metadata of many articles no longer get slower when more content is cached.
- Reading one article joins two tables. Both are read by their key, so this costs nothing that can be noticed.
- One value is stored twice: the date of an article with content. The database keeps it, not the code.
- The search index has six triggers and a view where it had three triggers. The order in which an article and its content are deleted matters to the index, and the trigger on `article` fixes that order.
- The migration takes long on a large database. A generated database of 1.2 GB with 490,000 articles, 147,000 of them with content, took about 2.5 minutes on a desktop computer, half of it for the search index. The backup before the migration is made as always ([ADR 0004](0004-database-upgrades.md)).
- The database file grows during the migration, in the measurement from 1.2 GB to 1.8 GB, because the content exists twice until the old rows are gone. The pages that become free are used again; the file does not shrink. The use that the settings page shows does not count free pages.
- Measured on that database after the migration: the two queries took about 0.12 s, against about 0.21 s before, as the best of six runs each. The times of single runs differed by a factor of up to three.
- The limits of the measurement: generated data, a warm file cache and plain SQLite, not the application. On a cold disk the difference is expected to be larger; that was not measured.

Not chosen:

- **The text columns last in `article`.** Measured, and it helps too little.
- **A stored mark "has content" on `article`**, to keep the partial index of ADR 0023. It would say the same as the row in `article_content`, and code would have to keep the two equal.
