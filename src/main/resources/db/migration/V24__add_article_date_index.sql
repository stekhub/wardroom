-- The page of the newest articles (spec 021) reads the articles from the newest date on and stops when it has
-- its page. Without this index it would sort all articles. The ID of the article is the row ID, which every
-- index ends with, so articles of the same date come out in the order of their IDs.
CREATE INDEX article_date ON article (date);
