# 0038. Read state on the article location

- Status: Accepted
- Date: 2026-12-01
- Supersedes: "Read state" in [ADR 0012](0012-data-model.md); the table `read_state` of [ADR 0018](0018-no-user-reference-in-mvp.md); "no schema change" in [ADR 0022](0022-older-articles-arrive-read.md)

## Context

ADR 0012 stores the read state as a row in `read_state` per article: a row means read, no row means unread. An unread article is therefore one that is *missing* from a table. To count the unread articles of a group, every article of the group has to be looked at.

Measured with generated data on a database of 39 GB with 8.2 million articles in 42 subscribed groups:

| | Time |
|---|---|
| The unread counts of the sidebar, as they were | 671 s |
| With the read state on the article and an index of the unread articles | 3.3 s |
| With the read state on the location and an index of the unread locations per group | 0.03 s |

The sidebar asks for these counts every 30 seconds. With 490,000 articles it already took 2.5 s.

With the read state on the article, the cost is the number of unread articles of the whole installation, because the index cannot know the group. With the read state on the location, the cost is the number of unread articles of one group, and it can be limited ([ADR 0040](0040-unread-counts-stop-at-500.md)).

A stored counter per group was considered and not chosen: many places would have to keep it right, a crosspost counts in several groups, and ignore rules change what counts without changing an article. A wrong counter does not repair itself.

Read ranges of article numbers per group were considered and not chosen: every list would have to compare numbers with ranges, and an article without a number in the group could not be marked.

## Decision

- `article_location` gets the column `unread`. It is true while the article is unread in that group.
- An index holds only the unread locations, by group: `article_location (newsgroup_id) WHERE unread = 1`.
- The table `read_state` is dropped. The time an article was read is no longer stored; nothing used it.
- **Reading and marking.** Marking an article as read or as unread changes all its locations in one statement. "Mark all as read" and "mark thread as read" do the same for every article they mark. So a crosspost is read in every group, as before.
- **There is no master copy.** Nothing checks or repairs the locations of a crosspost against each other. Should they ever differ, the article is shown as unread once more in one group.
- **A new location** of an article that already has locations takes over their read state: it is unread when one of them is.
- **An article without a location counts as read.** This is the owner's own post before the synchronization finds it, and a stub that was filled in by fetching its content. Marking such an article as unread changes nothing.
- A stub has no location and so no read state, as before.
- A query that needs the unread locations of a group writes the condition as `unread = 1`, so SQLite uses the index. The condition is built in one place, `UnreadLocations` of the `groups` module.

The migration fills `unread` from `read_state`: a location is unread when its article is no stub and had no row.

## Consequences

- The unread counts and the "new" markers cost as much as there are unread articles in the group, not as much as the group is large.
- Storing many read articles at once, as an import would, adds nothing to the index.
- The read state is deleted with the location. Unsubscribing and a renumbered group lost it before as well, because they delete the articles.
- When the server gives the number of an article to another article, the location of the first is deleted, and with it its read state. If the first article is found again, it arrives as a known article without a location and is read.
- The data model has one table less. The upgrade from an earlier version keeps the read state of every article.
- If several Wardroom users are ever introduced, the read state moves to a table per user and location ([ADR 0018](0018-no-user-reference-in-mvp.md)).
