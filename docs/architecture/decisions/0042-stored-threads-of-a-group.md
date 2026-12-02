# 0042. The threads of a group are stored

- Status: Accepted
- Date: 2026-12-02
- Supersedes: "one query per page, grouping the group's articles" in the technical design of [spec 008](../../specs/008-discussion-view/spec.md)

## Context

A thread is not stored anywhere. It is all articles with the same thread root. To show one page of the thread list of a group, the query has to know every thread of the group and its sort key: it reads all articles of the group, groups them by thread root and sorts the threads. The cost is the size of the group, not the size of the page.

Measured with generated data, for the first page of a thread list:

| Articles in the group | Time |
|---|---|
| 120,000 | 0.56 s |
| 500,000 | 7.8 s |
| 2,000,000 | about 3 minutes |

A prototype that read a page from stored rows took 0.009 s in the group of 2 million.

The times come from different runs and databases; they show the scale. Groups of this size come from loading much history, which an import of archives would do.

The change is made before release 1.0. The migration itself would cost the same later, because it only adds a table. But the list is the central view, and an error in it is better found before others use it.

## Decision

- A new table `thread_summary` has one row per thread and group, with what the thread list sorts by:
  - the card article, its number in the group and its date;
  - the message count;
  - the latest activity.
- The key is the group and the thread root. An article that has no place in a thread yet is a thread of its own, with itself as the thread root.
- The table has one index per order of the list: by latest activity, by the date of the card article, and by message count. A page reads about as many index entries as it shows.
- **Derived data.** Every row can be computed again from the articles and their locations. The articles are the truth; the table holds nothing of its own.
- **No unread count is stored.** It would change with every article that is read, and it depends on the ignore rules. The unread count of a card is computed for the threads of a page. "Next unread" starts from the index of the unread locations ([ADR 0038](0038-read-state-on-the-article-location.md)).
- **Ignore rules are a filter when the list is read.** They are never looked at when a row is written. A thread that the owner ignores has its row like any other, and the list skips it. Adding or removing a rule changes no row.
- **A date that is missing** is stored as the lowest number there is, in both date columns. So a thread without a date sorts as the oldest, as before, and the position of a page can be compared with one condition.

**How the rows are kept**

- The code keeps them, in the transaction that changes the articles. No trigger is involved.
- A row is never changed in part. The rows of the threads that changed are deleted and computed again from their articles. So a row cannot drift, and the cost is the size of those threads.
- Every change of a thread root goes through one class, the thread repository, which computes the rows of the threads an article was in before and is in afterwards.
- Code that adds or removes locations says which articles it touched. That is the synchronization.
- When a thread root or a card article is deleted, the database deletes the row with it (`ON DELETE CASCADE`). Articles that lose their root this way are threaded again in the same transaction, and their rows are written then.

**Repair**

- After an update of Wardroom, at the start, the rows of all groups are built again in the background, one group in one transaction. A version that corrects an error in this code repairs the rows this way.
- The version that built the rows last is stored in `app_setting`. With the same version nothing is done. Right after the migration, the rows are complete and only the version is stored.
- The rows are not checked at every start: that would read every article each time.

**Tests**

- After every integration test, the table is compared with what the articles say. The comparison is written a second time in the test sources and does not use the code it checks.

## Consequences

- A page of the thread list costs what it shows, in every order and in the date view. Measured in the application on a generated database of 2 million articles, in a group of 500,000 articles: 0.01 to 0.06 s for a page, against about 1.8 s before.
- Storing articles writes one more row per thread that got an article, with three index entries.
- Reading an article and marking it writes nothing here.
- A thread whose card article is hidden by a rule still costs one step when the list passes it. A group in which most threads are hidden reads more than a page.
- The migration reads every article once to fill the table; on that database it took 29 s.
- A row that is wrong shows as a thread in the wrong place or a missing thread, until the next update of Wardroom. No article is lost by it.

Not chosen:

- **A date on the thread root article.** An article has no group; the list needs the group first in its index, and a crossposted thread has other dates in each group.
- **A date on the location of the card article.** It saves the table, but the card article changes more often than the thread root, for example when older articles are loaded, and the value would have to move each time.
- **Triggers that keep or mark the rows.** No code path could forget a thread then. Code was chosen: the rules of a thread stay in one language, and the comparison after every test finds a path that forgets.
- **Only the latest activity stored.** The other orders would have stayed as slow as before.
