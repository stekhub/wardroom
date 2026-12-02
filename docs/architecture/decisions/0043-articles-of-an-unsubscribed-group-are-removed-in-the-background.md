# 0043. The articles of an unsubscribed group are removed in the background

- Status: Accepted
- Date: 2026-12-02
- Supersedes: "The unsubscribe cleanup runs in one transaction" in the technical design of [spec 004](../../specs/004-subscriptions/spec.md), and the lifecycle rule "Unsubscribe" of the [data model](../data-model.md) in its form of one transaction

## Context

Unsubscribing deleted the subscription, the locations of the group, its articles and its synchronized ranges in one transaction, while the owner waited.

Measured on a generated database of 4 million articles ([performance measurements](../performance-measurements.md)):

| Articles in the group | Time to unsubscribe |
|---|---|
| 10,000 | 12 s |
| 50,000 | 22 s |
| 250,000 | 58 s |

The time has two parts:

- Two statements looked for "articles without any location" by reading every article of the database. This is why a small group still took 12 s.
- Deleting one article costs about 0.1 to 0.2 ms: its index entries, its entry in the search index, its stored thread, and the checks of the references to it.

All of it was one transaction. Until it ended, no synchronization could store articles and nothing could be marked as read.

A foreign key with `ON DELETE CASCADE` does not fit: the group row stays, the article is the parent of its location and not the child, and an article must only go when its last location is gone.

## Decision

- **Unsubscribing deletes the subscription and the synchronized ranges of the group, nothing else.** It returns at once.
- **A job removes the articles in the background.** The locations that are left are its work list: a group that is not subscribed and still has locations is being removed. No further state is stored.
- **The job works a batch at a time, each in a short transaction.** Between two batches, other writes get their turn.
- **A batch is whole threads.** It starts from up to 1,000 locations of the group and takes every thread these articles are in. The rules of the threading for stubs and for articles that are also in another group apply as before, to these threads.
- **An article is deleted when its last location is gone**, as before. An article the owner posted from another group and that waits for its location there stays ([spec 009](../../specs/009-article-posting/spec.md)).
- **The job does not poll.** It runs after an unsubscribe and at the start of Wardroom, until nothing is left. A restart in the middle loses nothing, because the locations that are left say what remains to do.
- **Until its articles are gone, an unsubscribed group is invisible.** The sidebar, the thread list and the search show subscribed groups only, as before.
- **Subscribing again is refused while the group is being removed**, with `409` and a message that says so. Old read states and article numbers must not meet a new first synchronization.
- **Removing a server stays one transaction.** So does the removal of the articles of a renumbered group ([spec 005](../../specs/005-article-synchronization/spec.md)), where the group stays subscribed and must not be seen half empty.

**Articles without a location for another reason**

- A stub that was filled in when it was read has no location. The old cleanup removed such articles as a side effect of reading every article.
- The job removes them when it is done with the groups: after an unsubscribe and at the start. It looks for them outside a transaction, so nothing waits for that, and deletes them in batches.

## Consequences

- Unsubscribing takes the same short time for every group and every database size. Measured on the same database: 0.01 to 0.02 s.
- The work only moved, and it got slower in total: many small transactions cost more than one large one. The articles of the group of 250,000 were gone after 117 s, against 58 s before; 50,000 articles took 31 to 38 s, against 22 s. Nearly all of that time is the deletion of the article rows.
- Nobody waits for it, and other requests go on. While a removal ran, marking an article, the sidebar and a thread list took 0.02 to 0.04 s in the middle; the slowest of several hundred requests took 1 to 1.8 s, the length of one or two batches.
- For a short time, the database holds articles of a group that is not subscribed. Code that lists or counts articles has to ask for a subscription, as the search and the thread list do.
- Any group that is not subscribed and has locations is removed. No code may store locations for a group that is not subscribed.
- The file does not shrink when articles are removed. SQLite keeps the pages and uses them for later writes.
- A new subscription to a group that was just unsubscribed can be refused for a moment, or for about a minute with a very large group.

Not chosen:

- **Keeping the articles of an unsubscribed group.** Unsubscribing is the only way to get rid of the data of a group; the cache size limit deletes content only.
- **A trigger that deletes an article with its last location.** It would do the same work row by row in the transaction of the unsubscribe, so the wait would stay.
- **Only removing the two reads of every article.** The fixed 10 seconds would go, but a large group would still block all writes for a minute.
- **A column or table that marks a group as being removed.** The locations that are left say the same, and they cannot disagree with themselves.
