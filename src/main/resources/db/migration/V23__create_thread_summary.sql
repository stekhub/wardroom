-- The threads of a group, stored (ADR 0042). Until now a thread existed only as the articles with the same thread
-- root, so every page of a thread list had to read all articles of the group to know its threads and their order.

-- One row per thread and group: what the thread list sorts by. Everything in it can be computed again from the
-- articles and their locations; the application does so for the threads it changes. No ignore rule is looked at
-- here: what the owner ignores is left out when the list is read.
CREATE TABLE thread_summary (
    newsgroup_id    INTEGER NOT NULL REFERENCES newsgroup (id) ON DELETE CASCADE,
    -- The topmost article of the thread, which can be a stub. An article that has no place in a thread yet is a
    -- thread of its own. The row goes with this article.
    thread_root_id  INTEGER NOT NULL REFERENCES article (id) ON DELETE CASCADE,
    -- The article whose subject, author and date stand for the thread in this group (spec 006).
    card_article_id INTEGER NOT NULL REFERENCES article (id) ON DELETE CASCADE,
    -- The number of the card article in the group, for the date view (ADR 0021).
    card_number     BIGINT  NOT NULL,
    -- The date of the card article in milliseconds. Without a date it is the lowest number there is, so the
    -- thread sorts as the oldest (spec 008).
    card_date       BIGINT  NOT NULL,
    -- The articles of the thread that are located in the group and are no stubs.
    message_count   BIGINT  NOT NULL,
    -- The newest date among those articles, or the lowest number there is when none has a date.
    latest_activity BIGINT  NOT NULL,
    PRIMARY KEY (newsgroup_id, thread_root_id)
) WITHOUT ROWID;

-- One index per order of the thread list (spec 008, "Sorting"). A page reads as many entries as it shows.
CREATE INDEX thread_summary_activity ON thread_summary (newsgroup_id, latest_activity, thread_root_id);
CREATE INDEX thread_summary_card_date ON thread_summary (newsgroup_id, card_date, thread_root_id);
CREATE INDEX thread_summary_message_count
    ON thread_summary (newsgroup_id, message_count, latest_activity, thread_root_id);

-- Finds the rows that go with a card article when it is deleted.
CREATE INDEX thread_summary_card_article ON thread_summary (card_article_id);

-- Finds the rows that go with a thread root when it is deleted.
CREATE INDEX thread_summary_thread_root ON thread_summary (thread_root_id);

-- The threads that exist. The card article is the thread root when it is located in the group, otherwise the
-- oldest article of the thread there. The lowest number is written as a difference: SQLite reads the number
-- itself as a floating-point value.
INSERT INTO thread_summary (newsgroup_id, thread_root_id, card_article_id, card_number, card_date, message_count,
                            latest_activity)
SELECT newsgroup_id, thread_root, article_id, article_number,
       COALESCE(date, -9223372036854775807 - 1), message_count,
       COALESCE(latest_activity, -9223372036854775807 - 1)
FROM (SELECT article_location.newsgroup_id,
             COALESCE(article.thread_root_id, article.id) AS thread_root,
             article.id AS article_id,
             article_location.article_number,
             article.date,
             count(*) OVER thread AS message_count,
             max(article.date) OVER thread AS latest_activity,
             row_number() OVER (PARTITION BY article_location.newsgroup_id,
                                             COALESCE(article.thread_root_id, article.id)
                                ORDER BY CASE WHEN article.id = COALESCE(article.thread_root_id, article.id)
                                              THEN 0 ELSE 1 END,
                                         CASE WHEN article.date IS NULL THEN 1 ELSE 0 END,
                                         article.date,
                                         article_location.article_number) AS position
      FROM article_location
      JOIN article ON article.id = article_location.article_id
      WHERE NOT article.is_stub
      WINDOW thread AS (PARTITION BY article_location.newsgroup_id, COALESCE(article.thread_root_id, article.id)))
WHERE position = 1;

-- The summaries are complete for this schema. The application reads this at its start and does not build them
-- again right after the migration (ADR 0042).
INSERT INTO app_setting (key, value) VALUES ('thread_summary.built_by', 'migration')
ON CONFLICT (key) DO UPDATE SET value = excluded.value;
