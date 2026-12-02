# 0040. The unread counts of the sidebar stop at 500

- Status: Accepted
- Date: 2026-12-01

## Context

With the read state on the location ([ADR 0038](0038-read-state-on-the-article-location.md)), counting the unread articles of a group is a look into an index. That holds while no article has to be read for the count.

Three kinds of ignore rules need the article: an ignored author, an ignored thread and an ignored word in subjects ([spec 010](../../specs/010-ignoring/spec.md), [spec 023](../../specs/023-ignored-subject-words/spec.md)). With one such rule, every unread article of a group is read from the disk to see whether it counts. A group that is subscribed but rarely read collects unread articles without end, and the sidebar asks for the counts every 30 seconds.

Measured on a database of 39 GB with 282,000 unread articles, with every unread article read: 3.2 s when the count stops at 501 per group, which reads 21,000 articles. Without a stop, all 282,000 are read.

An exact number above a few hundred tells the owner nothing more than "many".

## Decision

- The unread count of a group in the sidebar is counted up to 500. A group with more shows "500+".
- The subscription list of the API gives `unreadCount`, at most 500, and `moreUnread`, which is true when the group has more.
- The limit is the same for every installation, with and without ignore rules, so the sidebar always behaves the same.
- The count looks at the articles only for the kinds of rules that exist. Without a rule for an author, a thread or a word, which is how an installation starts, it reads the index alone.
- The unread counts of a thread are not limited: the "new" marker of a card and the count of a row in the classic view.

## Consequences

- The cost of the sidebar no longer grows with the backlog of a group: at most 501 unread articles per group are looked at, plus those that an ignore rule leaves out.
- Above 500 the owner does not see the count go down while reading, until it is at 500 or below.
- "Next unread" is not affected: it needs to know only whether a group has unread articles.
