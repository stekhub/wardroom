-- The read state moves from its own table to the locations of the article (ADR 0038). Until now a row in
-- read_state meant "read", so an unread article was one that was missing there, and counting the unread articles
-- of a group meant looking at every article of the group.

-- True while the article is unread in the group. A location is read unless it is stored as unread.
ALTER TABLE article_location ADD COLUMN unread BOOLEAN NOT NULL DEFAULT FALSE;

-- What was unread stays unread: the article had no row in read_state. A stub is never unread.
UPDATE article_location
SET unread = TRUE
WHERE NOT EXISTS (SELECT 1 FROM read_state WHERE read_state.article_id = article_location.article_id)
  AND NOT EXISTS (SELECT 1 FROM article WHERE article.id = article_location.article_id AND article.is_stub);

-- Only the unread locations, by group: the unread counts and "next unread" read this index and nothing else.
-- A query has to write the condition as "unread = 1" for SQLite to use it.
CREATE INDEX article_location_unread ON article_location (newsgroup_id) WHERE unread = 1;

DROP TABLE read_state;
