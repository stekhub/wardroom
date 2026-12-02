-- The cached content of an article moves to its own table (ADR 0041). Until now it was stored in the row of the
-- article, so every query that read only the subject, the date or the thread of many articles also had to pass
-- the text of those that were opened once.

-- The article table is emptied and filled again below, so that its rows lie close together. The foreign keys
-- that point to it are checked at the end of the migration, when every article is back (ADR 0004).
PRAGMA defer_foreign_keys = ON;

-- The old index reads the text from the article table, and so do its triggers; both are created again below.
DROP TRIGGER article_search_insert;
DROP TRIGGER article_search_delete;
DROP TRIGGER article_search_update;
DROP TABLE article_search;

-- The cached content of an article: a row exists while the content is cached. The cache size limit deletes the
-- row (ADR 0023). A trigger below deletes it before its article is deleted; without that trigger the foreign key
-- refuses to delete the article.
CREATE TABLE article_content (
    article_id     INTEGER PRIMARY KEY REFERENCES article (id),
    -- The date of the article, so that the cleanup finds the oldest content with an index. Two triggers below
    -- keep it; the application does not write it.
    article_date   BIGINT,
    -- The header block as received.
    raw_headers    TEXT,
    -- The decoded plain text. HTML parts, attachments and binary content are never stored.
    body_text      TEXT,
    -- Whether the text is "format=flowed" (RFC 3676), and whether it was sent with "DelSp=yes".
    body_flowed    BOOLEAN NOT NULL DEFAULT FALSE,
    body_delsp     BOOLEAN NOT NULL DEFAULT FALSE,
    -- Whether a limit stopped the processing, so that the stored text is not all of the article.
    body_truncated BOOLEAN NOT NULL DEFAULT FALSE,
    -- The parts that are not displayed, as a JSON list of name, media type and size.
    omitted_parts  TEXT,
    -- When the content was fetched, in milliseconds.
    fetched_at     BIGINT  NOT NULL
);

INSERT INTO article_content (article_id, article_date, raw_headers, body_text, body_flowed, body_delsp,
                             body_truncated, omitted_parts, fetched_at)
SELECT id, date, raw_headers, body_text, COALESCE(body_flowed, FALSE), COALESCE(body_delsp, FALSE),
       COALESCE(body_truncated, FALSE), omitted_parts, content_fetched_at
FROM article
WHERE content_fetched_at IS NOT NULL;

-- The article keeps what the overview says of it and its place in its thread. Dropping the columns alone would
-- leave every row where it is, with the space of its text empty around it, and reading many articles would be
-- slower than before. So the rows are set aside, the table is emptied, and the rows are written again one after
-- the other. The table stays the same table: a table that others point to cannot be dropped in a migration.
DROP INDEX article_cached_content;

CREATE TABLE article_kept AS
SELECT id, message_id, is_stub, subject, "from", date, "references", bytes, lines, parent_id, thread_root_id,
       content_unavailable_at, author_key, posted_from_newsgroup_id, subject_words
FROM article;

-- Without this, deleting an article would first empty the two columns of every article that points to it.
UPDATE article SET parent_id = NULL, thread_root_id = NULL WHERE parent_id IS NOT NULL OR thread_root_id IS NOT NULL;

DELETE FROM article;

ALTER TABLE article DROP COLUMN raw_headers;
ALTER TABLE article DROP COLUMN body_text;
ALTER TABLE article DROP COLUMN body_flowed;
ALTER TABLE article DROP COLUMN body_delsp;
ALTER TABLE article DROP COLUMN body_truncated;
ALTER TABLE article DROP COLUMN omitted_parts;
ALTER TABLE article DROP COLUMN content_fetched_at;

INSERT INTO article (id, message_id, is_stub, subject, "from", date, "references", bytes, lines, parent_id,
                     thread_root_id, content_unavailable_at, author_key, posted_from_newsgroup_id, subject_words)
SELECT id, message_id, is_stub, subject, "from", date, "references", bytes, lines, parent_id, thread_root_id,
       content_unavailable_at, author_key, posted_from_newsgroup_id, subject_words
FROM article_kept
ORDER BY id;

DROP TABLE article_kept;

-- The cache cleanup deletes the content of the oldest articles first (ADR 0023). SQLite sorts NULL first, which
-- is the order the ADR asks for.
CREATE INDEX article_content_date ON article_content (article_date, article_id);

-- The copied date follows the article: when content is stored, and when the date of an article changes, which
-- happens when a stub is filled in.
CREATE TRIGGER article_content_date_insert AFTER INSERT ON article_content
BEGIN
    UPDATE article_content
    SET article_date = (SELECT date FROM article WHERE article.id = new.article_id)
    WHERE article_id = new.article_id;
END;

CREATE TRIGGER article_content_date_update AFTER UPDATE OF date ON article
BEGIN
    UPDATE article_content SET article_date = new.date WHERE article_id = new.id;
END;

-- What the full-text index reads: subject and author from the article, the text from its content. The
-- application leaves the view, the index and its shadow tables out of the generated database code.
CREATE VIEW article_search_source AS
SELECT article.id AS id, article.subject AS subject, article."from" AS "from", article_content.body_text AS body_text
FROM article
LEFT JOIN article_content ON article_content.article_id = article.id;

-- An external-content table: the index reads the text through the view and does not store it a second time.
CREATE VIRTUAL TABLE article_search USING fts5 (
    subject,
    "from",
    body_text,
    content = 'article_search_source',
    content_rowid = 'id',
    tokenize = 'unicode61 remove_diacritics 2'
);

-- The triggers keep the index up to date. An external-content index must be told the old values of a row
-- before they are gone, which is what the 'delete' command does: it needs exactly what was indexed.

-- A new article has no content yet.
CREATE TRIGGER article_search_insert AFTER INSERT ON article
BEGIN
    INSERT INTO article_search (rowid, subject, "from", body_text)
    VALUES (new.id, new.subject, new."from", NULL);
END;

-- The content goes first, while the article is still there, so that the index is told the text it had. After
-- that the article is indexed without text, which is what the next trigger takes away.
CREATE TRIGGER article_content_goes_first BEFORE DELETE ON article
BEGIN
    DELETE FROM article_content WHERE article_id = old.id;
END;

CREATE TRIGGER article_search_delete AFTER DELETE ON article
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    VALUES ('delete', old.id, old.subject, old."from", NULL);
END;

-- When a stub is filled in. The text is the one the article has at that time.
CREATE TRIGGER article_search_update AFTER UPDATE OF subject, "from" ON article
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    VALUES ('delete', old.id, old.subject, old."from",
            (SELECT body_text FROM article_content WHERE article_id = old.id));
    INSERT INTO article_search (rowid, subject, "from", body_text)
    VALUES (new.id, new.subject, new."from",
            (SELECT body_text FROM article_content WHERE article_id = new.id));
END;

-- When the content of an article is fetched: until then it was indexed without text.
CREATE TRIGGER article_search_content_insert AFTER INSERT ON article_content
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    SELECT 'delete', article.id, article.subject, article."from", NULL
    FROM article WHERE article.id = new.article_id;
    INSERT INTO article_search (rowid, subject, "from", body_text)
    SELECT article.id, article.subject, article."from", new.body_text
    FROM article WHERE article.id = new.article_id;
END;

-- When the content is fetched again.
CREATE TRIGGER article_search_content_update AFTER UPDATE OF body_text ON article_content
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    SELECT 'delete', article.id, article.subject, article."from", old.body_text
    FROM article WHERE article.id = old.article_id;
    INSERT INTO article_search (rowid, subject, "from", body_text)
    SELECT article.id, article.subject, article."from", new.body_text
    FROM article WHERE article.id = new.article_id;
END;

-- When the cache size limit deletes the content, and before an article is deleted.
CREATE TRIGGER article_search_content_delete AFTER DELETE ON article_content
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    SELECT 'delete', article.id, article.subject, article."from", old.body_text
    FROM article WHERE article.id = old.article_id;
    INSERT INTO article_search (rowid, subject, "from", body_text)
    SELECT article.id, article.subject, article."from", NULL
    FROM article WHERE article.id = old.article_id;
END;

-- The index for the articles that exist.
INSERT INTO article_search (article_search) VALUES ('rebuild');
