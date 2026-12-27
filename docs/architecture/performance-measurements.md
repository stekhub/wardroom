# Performance Measurements

A record of how Wardroom behaves with a large database, measured on 2026-12-02, before release 1.0. It compares the version before the changes of [ADR 0038](decisions/0038-read-state-on-the-article-location.md) to [ADR 0042](decisions/0042-stored-threads-of-a-group.md) with the version after them, and it lists what is still slow. Later measurements follow in their own sections; the last one, of 2026-12-22 and 2026-12-23, is about the sidebar, the newest articles and the search.

This is a record, not a specification. The numbers come from one desktop machine and show the scale, not exact values. A small computer will be slower.

## How it was measured

- A generated database: 4,085,000 articles in 42 subscribed groups, 407,000 of them with cached content, 5.0 GB. The groups have 10,000 to 1,000,000 articles. About 4 % of the articles are unread. Nothing in it comes from a real server.
- "Before" is the build of version 0.12.0 (schema 20). "Now" is the build with schema 23.
- Both versions got the same database and the same requests, through the API. The new version migrated the database first.
- A local fake NNTP server supplied the new articles for the synchronization.
- A request that reads was sent three times and the best time counts. A request that writes was sent once.

## Results

| Use case | Before | Now |
|---|---|---|
| Sidebar with unread counts | 21.8 s | 0.03 s |
| Sidebar with an ignored author / an ignored word | 22.2 s / 22.8 s | 0.30 s / 0.44 s |
| Thread list page, group of 1,000,000 (any order) | 3.9–4.1 s | 0.013–0.017 s |
| Thread list page, 250,000 | 1.2–1.3 s | 0.011–0.016 s |
| Thread list page, 100,000 | 0.58–0.62 s | 0.010–0.022 s |
| Thread list page, 50,000 | 0.34–0.36 s | 0.010–0.017 s |
| Thread list page, 10,000 | 0.11 s | 0.011 s |
| Thread list, 1,000,000, with an ignored author or word | 3.9–4.1 s | 0.009–0.015 s |
| Date view, 1,000,000 | 3.8 s | 0.012 s |
| Next unread thread, 1,000,000 / 250,000 / 100,000 | 3.5 s / 1.1 s / 0.53 s | 0.18 s / 0.07 s / 0.04 s |
| Next unread thread, 1,000,000, nothing unread | 3.5 s | 0.007 s |
| Open a thread | 0.01 s | 0.01 s |
| Read a cached article | 0.012 s | 0.007 s |
| Mark an article as read or unread | 0.005–0.02 s | 0.01 s |
| Mark a thread as read, 1,000,000 | 1.1 s | 0.01 s |
| Mark all as read, 100,000 / 1,000,000 | 0.35 s / 1.7 s | 0.11 s / 0.52 s |
| Search, word in 0.001 % / 0.1 % of the texts | 0.007 s / 0.020 s | 0.009 s / 0.023 s |
| Search, word in 10 % / 50 % of the texts | 0.34 s / 1.17 s | 0.41 s / 1.35 s |
| Search, a word that is common in subjects | 5.3 s | 5.4 s |
| Synchronization, 5,000 new articles, group of 100,000 / 250,000 | 27.8 s / 43.9 s | 7.2 s / 10.7 s |
| Synchronization, nothing new, 1,000,000 | 11.4 s | 2.8 s |
| Synchronization run over 39 groups, nothing new | 70 s | 21 s |
| Thread list right after a synchronization, 100,000 / 250,000 | 0.68 s / 1.34 s | 0.04 s / 0.02 s |
| Cache cleanup, content of 377,000 articles deleted | 58 s | 39 s |
| Unsubscribe, 10,000 / 50,000 / 250,000 | 14.4 s / 22.9 s / 117 s | 11.7 s / 21.8 s / 57.9 s; 0.01–0.02 s with ADR 0043 (see below) |
| Sidebar after unsubscribing | 64 s | 0.011 s |
| Start of the application | 3.9 s | 3.3 s |

While the old version synchronized or unsubscribed, other requests failed with "database is locked", the login among them. The new version answered every request of the measurement.

## What was changed, and why it helps

**1. The read state is on the article location ([ADR 0038](decisions/0038-read-state-on-the-article-location.md)).**

- Before, an article was unread when it had no row in a table of read articles. To count unread articles, the database had to look at every location of a group and ask for each one whether that row was missing. The cost was the size of the group.
- Now a location has the column `unread`, and an index holds the unread locations only. Counting reads only what is unread.
- This is what made the sidebar, "mark thread as read" and "mark all as read" fast.

**2. The unread count of the sidebar stops at 500 ([ADR 0040](decisions/0040-unread-counts-stop-at-500.md)).**

- A group with 40,000 unread articles costs no more than one with 500.
- The count reads the articles themselves only for the kinds of ignore rules that exist. With a rule for an author or a word, the sidebar took 0.3 to 0.4 s, without one 0.03 s.

**3. A first synchronization stores its articles as read ([ADR 0039](decisions/0039-first-synchronization-arrives-read.md)).**

- Loading history does not fill the index of the unread locations.

**4. The content of an article is in its own table ([ADR 0041](decisions/0041-article-content-in-its-own-table.md)).**

- Before, the text of an article was in the row of the article. A query that only needed dates or subjects still had to pass over the text.
- Now the rows of `article` are small, and more of them fit in one page. The time of a query over many articles no longer depends on how much content is cached.
- The cache cleanup deletes a row and no longer rewrites the article. It took 39 s in place of 58 s.

**5. The threads of a group are stored ([ADR 0042](decisions/0042-stored-threads-of-a-group.md)).**

- Before, a page of the thread list read every article of the group, grouped them into threads and sorted the threads. The cost was the size of the group: 4 s for 1,000,000 articles.
- Now `thread_summary` has one row per thread, with one index per order of the list. A page reads about as many rows as it shows: 0.01 to 0.02 s in every group and every order.
- The unread count of a card is computed for the threads of the page only.
- "Next unread" starts from the unread locations of the group and not from all its threads.

**6. The synchronization became faster without a change of its own.**

- It took about a quarter of the time. The cause was not examined. It is likely the same as in points 4 and 5: the threading after a synchronization reads the articles of the group, whose rows are smaller now.

## Still slow

**1. Unsubscribing: 12 to 58 s. Solved afterwards by [ADR 0043](decisions/0043-articles-of-an-unsubscribed-group-are-removed-in-the-background.md).**

With ADR 0043, unsubscribing deletes the subscription only and the articles are removed in the background. Measured on the same database:

| | Group of 25,000 | 50,000 | 250,000 |
|---|---|---|---|
| The request | 0.02 s | 0.02 s | 0.01 s |
| Until the articles are gone | 22 s | 31–38 s | 117 s |

- While a removal ran, other requests were sent all the time: marking an article, the sidebar, a thread list of the largest group. They took 0.02 to 0.04 s in the middle. The slowest of several hundred took 1 to 1.8 s, the length of one or two batches.
- The removal takes about twice as long in total as the one transaction did. Samples of the job show that nearly all of the time is the deletion of the article rows; many small transactions cost more there than one large one.
- Subscribing again was refused with `409` during the removal and worked afterwards.

What was found before the change:

The time was taken apart by running the statements of the cleanup one by one on the database, in a transaction that was rolled back. It has two parts:

- **A fixed part that grows with the database, not with the group.** Two statements look for "articles without any location" by reading every article of the database: one when the threads of the group are taken apart, one when the articles are deleted. Each took 1.6 to 1.9 s for 4 million articles with the data in memory, and more in the application. This is why a group of 10,000 articles still takes 12 s.
- **A part per article.** Deleting one article costs about 0.1 to 0.2 ms: its index entries, its entry in the search index, its stored thread, and the checks of the references to it. For 250,000 articles that is most of a minute.

The whole cleanup was one transaction. Other writes waited until it ended.

Removing a server and the articles of a renumbered group still work this way.

**2. Search for a common word: 1.4 to 5.4 s.**

- A word that is in half of the texts took 1.4 s, a word that is common in subjects 5.4 s. Rare words take 0.01 to 0.02 s.
- This did not change. For frequent words the new version is 15 to 20 % slower; the cause of that difference was not examined.
- The cause of the time itself: the cost is the number of matches, not the size of the page. The query ranks every match, reads the article of every match and looks up its subscribed group, and only then sorts and takes the first 20. The word that is common in subjects matched 1,268,000 articles, because every reply repeats the subject.
- The query was taken apart on the database, for that word: ranking all matches in the index 0.65 to 1.0 s; the article row of every match 0.9 s more; its subscribed group 1.3 s more. The read state, the excerpt and the text cost nothing measurable; SQLite computes them for the rows of the page only.
- Taking the 20 best matches from the index first and reading the rest for those 20 only took 1.1 s in place of 2.8 s. The ranking of all matches stays as a floor; the index has no way to stop early. A query in two steps also has to fetch more when stubs, articles outside subscribed groups or ignored articles fall out of the 20. Not changed.

**3. Migration 22: 15.6 minutes for this database.**

- It runs once. Migration 21 took 2 s, migration 23 took 22 s, the backup before them 10 s.
- The file grew from 5.0 to 7.4 GB, although the data in it got slightly smaller (4.98 to 4.91 GB). The migration sets every article aside in a second table and writes it back. SQLite keeps the freed pages in the file and uses them for later writes. The file does not shrink without a `VACUUM`.

**4. A synchronization that finds nothing new still costs time by group size.**

- About 0.6 s per 100,000 articles of the group; 2.8 s for the group of 1,000,000.
- New articles cost about 1.5 to 2 ms each.

**5. One scheduled task failed once with "database is locked"** during the synchronization run over 39 groups. The run takes the write lock group after group, and the task waited longer than five seconds.

**6. The write-ahead file was 2.5 GB after the cache cleanup** and kept that size on disk until the database was closed.

**7. Removing a server and a renumbered group are still one transaction each.**

- Neither was measured. Both work as unsubscribing did before ADR 0043, so with millions of articles they hold up every other write for minutes. The code has a comment at both places.
- With one server this hurts least: when the server is removed, nothing else wants to write.
- The direction for later, when several servers or imported sources are added: removing a server unsubscribes all its groups, and the job of ADR 0043 removes their articles in batches. The locations point to their group and the groups to their server, so both rows have to stay until the job is done. The server then needs a state "being removed": hidden everywhere, its password deleted at once, and a last step that deletes the groups, their ignore rules and the server row when the last location is gone. A new server can be added meanwhile.

## With the memory settings of the image

The measurements above ran with a heap of 512 MB and the default settings of Java. The image runs with `-Xmx160m -XX:+UseSerialGC -XX:TieredStopAtLevel=1` and two settings for the heap ratio. The use cases were run again with exactly these, on the same database (3.4 million articles by then).

**Memory**

- No out-of-memory error in any use case: reading, searching, marking, ignoring, a synchronization with 10,000 new articles in the group of 1,000,000, unsubscribing with its removal, and removing the server.
- The heap came closest to its limit while the group of 1,000,000 was synchronized: up to 144 MB in use, and 101 MB still in use after a full collection. This also happens when the synchronization finds nothing new (97 MB). Everything else stayed far below; removing the server needed 31 MB.
- So 160 MB is enough for a group of a million articles, with little room left. A group of two million was not tried and may not fit.

**Speed**

| Use case | Default settings, 512 MB | Settings of the image |
|---|---|---|
| Synchronization, 5,000 new articles, group of 100,000 / 250,000 | 7.2 s / 10.7 s | 20.5 s / 38.2 s |
| Synchronization, 10,000 new articles, group of 1,000,000 | not measured | 76 s |
| Synchronization run, nothing new | 21 s (39 groups) | 58 s (34 groups) |
| Removal after unsubscribing, 100,000 | about 60 s (estimated from 50,000 and 250,000) | 51 s |
| Thread list, sidebar, marking | 0.01–0.03 s | 0.01–0.08 s |
| Sidebar with an ignored author / word | 0.30 s / 0.44 s | 0.65 s / 1.1 s |
| Search, a word that is common in subjects | 5.4 s | 12.8 s |
| Removing the server (3.2 million articles) | not measured | 379 s |

- In this run the synchronization and the search looked two to three times slower than with the default settings. The second run below shows that the settings were not the cause: the requests were sent while the first synchronization ran, the subject fallback held the write lock for seconds, and the search waited for both. Read the right column of this table as "under load, before the two fixes", not as the cost of the settings.

**A defect found on the way: after one wait of more than five seconds for the database, requests keep failing**

- A transaction takes the write lock when it begins and waits for it up to five seconds. When the wait is longer, the request fails with "database is locked". That alone is as designed.
- But the database connection that failed stays in the pool in a broken state. Every later request that gets this connection writes its changes and then fails with "cannot commit - no transaction is active" and status `500`. This goes on until Wardroom is restarted. In the measurement, the login failed for good afterwards, and an unsubscribe answered `500` although it had been done.
- The old version has the same defect; it is what made its login fail for 18 minutes during the first measurement.
- What made a wait longer than five seconds here: with the settings of the image, the synchronization of the group of 1,000,000 holds the write lock for 7 to 9 seconds at a time, also when it finds nothing new. With the default settings it stayed under five seconds, which is why the first measurement did not show the defect in the new version.
- Fixed afterwards, in two parts:
  - A connection whose transaction could not begin is put right before it goes back to the pool (`LockWaitRecovery` in the `platform` module). A test holds the write lock longer than the busy timeout and then uses the same connection again; it failed before the change.
  - A synchronization that finds nothing new no longer evaluates the subject fallback of the group. That evaluation reads every thread root of the group inside a write transaction; it was the 0.6 s per 100,000 articles of point 4 above, the seconds of write lock, and the 97 MB of memory. It still runs whenever an article of the group got its place.
- Still open: with new articles, the fallback is evaluated after every stored chunk, and when the content of an article is fetched for the first time. In a group of a million that holds the write lock for seconds each time. A request that waits longer than five seconds for the lock still fails once with "database is locked"; it no longer breaks the requests after it.

## With and without `TieredStopAtLevel=1`

After the two fixes, the use cases were run twice more with the heap of 160 MB of the image: once with `-XX:TieredStopAtLevel=1`, as the image sets it, and once without. This option keeps the optimizing compiler of Java switched off to save memory. Both runs started from the same fresh database (4,085,000 articles, schema 23) and did the same steps in the same order, one after the other on the same computer. This time the requests were sent after the first synchronization had ended.

**Speed**

| Use case | With the option (the image) | Without the option |
|---|---|---|
| Start of the application | 4.0 s | 3.5 s |
| Synchronization, 10,000 new articles, group of 1,000,000 | 48.4 s | 43.5 s |
| Synchronization, 10,000 new articles, group of 250,000 | 23.1 s | 20.5 s |
| Synchronization, 10,000 new articles, group of 100,000 | 17.1 s | 15.0 s |
| First synchronization run (42 groups, three of them with new articles) | 97 s | 87 s |
| Synchronization of the group of 1,000,000, nothing new | 1.0 s | 1.0 s |
| All 74 reading requests, first pass | 10.3 s | 10.2 s |
| All 74 reading requests, third pass | 9.9 s | 9.8 s |
| Search, a word in 50 % of the texts | 1.35 s | 1.33 s |
| Search, a word that is common in subjects | 5.4 s | 5.4 s |
| Sidebar with an ignored author / word | 0.31 s / 0.43 s | 0.31 s / 0.43 s |
| All 25 marking, ignoring and unsubscribing requests | 2.2 s | 2.2 s |
| Removal after unsubscribing, 100,000 | 23.4 s | 22.2 s |
| Cache cleanup, content of 367,000 articles | 45.8 s | 45.3 s |
| Removing the server (4.1 million articles) | 279 s | 277 s |

**Memory**

| | With the option (the image) | Without the option |
|---|---|---|
| Memory Java reports as in use by itself, after the reading requests | 327 MB | 351 MB |
| Of that, compiled code | 24 MB | 36 MB |
| Memory of the process, after the reading requests | 376 MB | 451 MB |
| Memory of the process, at the end | 390 MB | 490 MB |
| Memory of the process, highest value | 485 MB | 585 MB |
| Heap in use, highest value | 146 MB | 146 MB |
| Out-of-memory errors | none | none |

- The memory of the process is the working set on Windows. On Linux the numbers differ, but the difference between the two columns should be similar. The highest value of both runs was reached while the server was removed.

**What it shows**

- The option costs about 10 % in the synchronization, which is mostly Java code. Everything else is the same within the accuracy of the measurement: reading, searching, marking and the removals spend their time in SQLite, where the compiler of Java changes nothing.
- Without the option the process holds 75 to 100 MB more. Java's own count explains about 25 MB of it (compiled code); the rest is memory the optimizing compiler used while it worked and the process kept.
- So the option is a good trade for a small computer: little speed for a tenth to a fifth of the memory.
- With the image settings and the two fixes, the times are those of the first measurement with 512 MB and the default settings: the search for a common word 5.4 s in both, the sidebar with an ignored author 0.31 s against 0.30 s, the synchronization about 1.7 to 2.3 ms per new article against 1.4 to 2.1 ms.
- No request failed in either run, and no connection broke. The synchronization of the group of 1,000,000 with nothing new takes 1.0 s; before the fix it held the write lock for 7 to 9 seconds. The scheduled task of point 5 still failed five to six times with "database is locked" while the server was removed; nothing else did.
- Each variant ran once. Differences of a few percent are not significant.

## Sidebar, newest articles and search with threads that began outside the group (2026-12-22)

Found by the owner while testing step 28: pages hung, and requests failed after 30 seconds with "Connection is not available". Measured on a copy of a database with 306,000 articles in 47 subscribed groups, most of them unread, and with rules for authors, threads and words.

| Use case | Before | Now |
|---|---|---|
| Sidebar with unread counts, 47 groups | 5.4 s | 0.11 s |
| A page of the newest articles | 0.7 to 1.4 s | 0.002 to 0.004 s |

- **The counts and the list looked for the card article of a thread among its articles.** When the thread root is not in the group, that reads the whole thread, again for every unread article of it. The generated database of the first measurement did not show this. Both now read the card article from the stored threads ([ADR 0042](decisions/0042-stored-threads-of-a-group.md)). The results are the same.
- **The requests blocked each other.** The sidebar counted each group while the query over the groups was still open, which takes a second connection. Four such requests at the same time held all four connections, and each waited for one more until the timeout. The groups are now read first, so a request needs one connection at a time. A test holds all other connections and asks for the list.
- **The search had the same cause.** It looked for the card article of every match before it took the page of 20 results, when there was an ignored word. It now reads the stored threads too. Measured on a later copy with 338,000 articles, with the same results before and after for the words marked "same":

| Search word | Matches | Before | Now | Results |
|---|---|---|---|---|
| Rare word | 58 | 0.24 s | 0.003 s | same |
| Word in the title of a long thread | 257 | 2.5 s | 0.006 s | same |
| Word in the title of a long thread | 1,186 | 4.0 s | 0.012 s | same |
| Word in the title of a long thread | 2,791 | about 18 s | 0.03 s | same |
| Word in the title of a long thread | 3,550 | about 24 s | 0.04 s | same |
| Less common word | 740 | about 64 s | 0.016 s | same |
| Common word | 11,903 | stopped after 90 s | 0.1 s | not compared |
| Most common word | 245,740 | stopped after 6 s | 1.4 to 1.6 s | not compared |

The times with "about" were measured while other searches ran. What is left for the most common words is the cost of ranking every match, point 2 of the first measurement.

**Measured again with the finished code (2026-12-23)**

A new copy of the same database, with 338,000 articles, and the database code called directly, without the API. The same search code took twice as long as the day before; the cause was not found. So these times compare with each other, not with the tables above.

| Use case | Before | Now |
|---|---|---|
| Sidebar, first call / later calls | not measured | 1.0 s / 0.2 to 0.3 s |
| 40 sidebar requests, 20 at a time, on 4 connections | not measured | all done in 3 s, the slowest in 1.9 s |
| A page of the newest articles | not measured | 0.003 to 0.05 s |
| Search, rare word, 58 matches | 0.47 s | 0.002 s |
| Search, title word, 257 matches | 5.0 s | 0.01 s |
| Search, title word, 1,186 matches | 8.2 s | 0.02 s |
| Search, common word, 11,903 matches | not measured | 0.2 s |
| Search, most common word, 245,740 matches | not measured | 2.7 to 2.9 s |

- No request waited for the timeout of the connection pool.
- The three searches measured with both versions had the same results.

## Not measured

- "Load older", jump to date, and posting.
- The group list of a server; the database has only 42 groups.
- The browser.
- A small computer.
