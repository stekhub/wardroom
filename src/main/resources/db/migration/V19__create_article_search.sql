-- The full-text index of the search (spec 016; data model).

-- An external-content table: the index reads the text from article and does not store it a second time. The
-- application leaves this table and its shadow tables out of the generated database code.
CREATE VIRTUAL TABLE article_search USING fts5 (
    subject,
    "from",
    body_text,
    content = 'article',
    content_rowid = 'id',
    tokenize = 'unicode61 remove_diacritics 2'
);

-- The triggers keep the index up to date. An external-content index must be told the old values of a row
-- before they are gone, which is what the 'delete' command does.
CREATE TRIGGER article_search_insert AFTER INSERT ON article
BEGIN
    INSERT INTO article_search (rowid, subject, "from", body_text)
    VALUES (new.id, new.subject, new."from", new.body_text);
END;

CREATE TRIGGER article_search_delete AFTER DELETE ON article
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    VALUES ('delete', old.id, old.subject, old."from", old.body_text);
END;

-- Also when the content of an article is fetched or emptied by the cache cleanup, and when a stub is filled in.
CREATE TRIGGER article_search_update AFTER UPDATE OF subject, "from", body_text ON article
BEGIN
    INSERT INTO article_search (article_search, rowid, subject, "from", body_text)
    VALUES ('delete', old.id, old.subject, old."from", old.body_text);
    INSERT INTO article_search (rowid, subject, "from", body_text)
    VALUES (new.id, new.subject, new."from", new.body_text);
END;

-- The index for the articles that exist.
INSERT INTO article_search (article_search) VALUES ('rebuild');
