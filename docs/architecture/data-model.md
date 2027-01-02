# Data Model

Reference for Wardroom's persistent data. Decisions and their rationale are in [ADR 0012](decisions/0012-data-model.md), [ADR 0013](decisions/0013-synchronization-and-caching.md), [ADR 0014](decisions/0014-plain-text-article-display.md) and, for the read state, [ADR 0038](decisions/0038-read-state-on-the-article-location.md). This document is updated as the model evolves; column types and indexes are finalized in the migrations.

## Overview

```text
subscription >── newsgroup >── nntp_server
                     │
                     ├─< synced_range
                     ├─< thread_summary >── article
                     └─< article_location >── article ──< article_content
```

An article has at most one row in `article_content`.

`ignore_rule` stands alone; it matches articles by value, not by reference ([spec 010](../specs/010-ignoring/spec.md)).

`wardroom_user` stands alone: it is used only for authentication and referenced by no other table ([ADR 0018](decisions/0018-no-user-reference-in-mvp.md)).

Most tables use an integer surrogate primary key (`id`). `article_content` and `thread_summary` have other keys, named in their sections. Timestamps are UTC epoch milliseconds.

## Tables

### `wardroom_user`

The local Wardroom account (authentication only). The MVP has exactly one row.

| Column | Notes |
|---|---|
| `username` | Unique |
| `password_hash` | Argon2id |
| `failed_logins` | Consecutive failed logins, for the login throttling ([spec 011](../specs/011-login-throttling-and-session-timeout/spec.md)) |
| `login_blocked_until` | End of the waiting time of the throttling; nullable |
| `totp_secret` | Secret of two-factor authentication, encrypted with the key file ([spec 012](../specs/012-two-factor-authentication/spec.md), [ADR 0035](decisions/0035-two-factor-authentication.md)); nullable |
| `totp_enabled` | Whether a login needs a code |
| `totp_last_used_period` | The 30-second period of the last accepted code, so a code works once; nullable |

Sessions are stored in the Spring Session JDBC tables ([spec 001](../specs/001-user-authentication/spec.md)).

### `recovery_code`

The one-time recovery codes of the account ([spec 012](../specs/012-two-factor-authentication/spec.md)). The table is emptied when two-factor authentication is turned off and when an account is created.

| Column | Notes |
|---|---|
| `code_hash` | SHA-256 of the code; unique |

### `nntp_server`

Instance-level server configuration. The MVP allows exactly one row (enforced in the application).

| Column | Notes |
|---|---|
| `name` | Display label |
| `host` | |
| `port` | Default from TLS mode: 563 for `IMPLICIT`, 119 for `NONE` |
| `tls_mode` | `IMPLICIT` (default), `NONE`; `STARTTLS` later |
| `auth_method` | `NONE`, `USER_PASS`; `USER_PASS` requires `IMPLICIT` |
| `username` | Nullable |
| `password_encrypted` | AES-256-GCM, versioned format; nullable |
| `max_connections` | Per-server connection limit |
| `credentials_invalid` | Set on response 481, cleared when credentials are edited |
| `groups_refreshed_at` | Last successful group list refresh |
| `groups_refresh_error` | Last refresh failure, nullable |
| `posting_name`, `posting_email`, `posting_signature` | Posting identity, nullable until first set ([spec 009](../specs/009-article-posting/spec.md)) |
| `posting_host`, `posting_port`, `posting_tls_mode` | The separate posting server ([spec 002](../specs/002-nntp-server-configuration/spec.md)); all empty when posts go to the server itself |
| `posting_auth_method` | Empty when the posting server uses the login of the server; otherwise `NONE` or `USER_PASS` |
| `posting_username`, `posting_password_encrypted` | The posting server's own login, nullable; the password in the format of `password_encrypted` |

### `newsgroup`

A group as it exists on one server. Unique on `(server_id, name)`.

| Column | Notes |
|---|---|
| `server_id` | FK `nntp_server` |
| `name` | Logical identity across servers |
| `description` | From `LIST NEWSGROUPS`, nullable |
| `posting_status` | Posting allowed, not allowed, or moderated |
| `low_watermark`, `high_watermark` | Article number range reported by the server |
| `last_synced_at` | Last successful synchronization |
| `last_sync_error` | Last failure, nullable |
| `removed_at` | Set when the group disappears from the server's list; never deleted for that reason |
| `activity_older_at`, `activity_older_high_watermark` | The older baseline of the activity: a time and the high watermark the group list refresh read then ([spec 003](../specs/003-newsgroup-discovery/spec.md)). Nullable until the first refresh |
| `activity_younger_at`, `activity_younger_high_watermark` | The younger baseline; it becomes the older one when it is 7 days old |
| `articles_per_day` | The activity, computed by the group list refresh from the older baseline. Nullable: not known while the older baseline is less than a day old |

`high_watermark` is also written by the synchronization of the group; the baselines are written by the group list refresh only.

### `synced_range`

A range of article numbers whose overviews have been fetched ([ADR 0021](decisions/0021-jump-to-date.md)). A group has none before its first synchronization and any number afterwards. Ranges of a group never overlap; touching or overlapping ranges are merged.

| Column | Notes |
|---|---|
| `newsgroup_id` | FK `newsgroup` |
| `first_number`, `last_number` | Inclusive |

### `subscription`

Unique on `newsgroup_id`.

| Column | Notes |
|---|---|
| `newsgroup_id` | FK `newsgroup` |

### `article`

One row per `Message-ID`. Unique on `message_id`.

| Column | Notes |
|---|---|
| `message_id` | Verbatim, including angle brackets; compared exactly |
| `is_stub` | True for referenced articles not stored locally; all other metadata is null |
| `subject` | RFC 2047 decoded |
| `from` | RFC 2047 decoded |
| `author_key` | Email address from `from`, lowercased and trimmed, else the display name; null for stubs; indexed ([spec 010](../specs/010-ignoring/spec.md)) |
| `subject_words` | The subject lowercased, with every character that is no letter and no digit replaced by a space, runs of spaces made one, and one space before and after; null for stubs ([spec 023](../specs/023-ignored-subject-words/spec.md)) |
| `date` | UTC epoch milliseconds; indexed, for the newest articles of all groups ([spec 021](../specs/021-newest-articles/spec.md)) |
| `references` | Raw `References` value |
| `bytes`, `lines` | From the overview |
| `parent_id` | FK `article`; direct parent, a real article or a stub; derived, recomputable ([spec 006](../specs/006-threading/spec.md)) |
| `thread_root_id` | Topmost ancestor, can be a stub; derived, recomputable; indexed ([spec 008](../specs/008-discussion-view/spec.md)) |
| `content_unavailable_at` | Set when the server answered `430`; cleared by a successful retry ([spec 007](../specs/007-article-reading/spec.md)) |
| `posted_from_newsgroup_id` | FK `newsgroup`; set for articles posted with Wardroom, shown as "Sent" until they have a location ([spec 009](../specs/009-article-posting/spec.md)) |

The cached content of an article is not here; it is in `article_content`.

### `article_content`

The cached content of an article ([ADR 0041](decisions/0041-article-content-in-its-own-table.md)). The key is `article_id`. A row exists while the content is cached, and nothing else says that an article has content.

| Column | Notes |
|---|---|
| `article_id` | Primary key; FK `article` |
| `article_date` | The date of the article, a copy that the database keeps; indexed with `article_id` for the cache cleanup ([ADR 0023](decisions/0023-cache-size-limit.md)) |
| `raw_headers` | Full header block as received |
| `body_text` | Decoded plain text, UTF-8 |
| `body_flowed` | True when the text is `format=flowed` (RFC 3676); it is stored as received and unwrapped at display time ([spec 007](../specs/007-article-reading/spec.md)) |
| `body_delsp` | True when the flowed text was sent with `DelSp=yes`: the space before a soft line break is not part of the text |
| `body_truncated` | True when a limit stopped the processing, so the stored text is not all of the article ([spec 007](../specs/007-article-reading/spec.md)) |
| `omitted_parts` | Parts not displayed (name, media type, size) |
| `fetched_at` | When the content was fetched |

- The application never writes `article_date`. Two triggers do: one when content is stored, one when the date of an article changes, which happens when a stub is filled in.
- When an article is deleted, a trigger on `article` deletes its content first. Code that deletes articles does not have to think of the content. The foreign key has no cascade, so the trigger is the only way the content goes with its article.

### `article_search`

The full-text index of the search ([spec 016](../specs/016-full-text-search/spec.md)): an FTS5 table of SQLite over `subject` and `from` of `article` and `body_text` of `article_content`, with the tokenizer `unicode61` and `remove_diacritics 2`.

- It is an external-content table: the text is read through the view `article_search_source`, which joins the two tables, and is not stored a second time. Its row ID is the article ID.
- Triggers keep it up to date. On `article`: after an insert, after a delete, and after an update of `subject` or `from`. On `article_content`: after an insert, after a delete, and after an update of `body_text`. So the index follows when content is fetched, when the cache size limit deletes it and when a stub is filled in, without code of its own.
- The index must be told the values a row had before they are gone. So the content of an article is deleted before the article, by the trigger named above; a migration must keep this order.
- The view, the table and its shadow tables (`article_search_data`, `article_search_idx`, `article_search_docsize`, `article_search_config`) are left out of the generated database code.
- A migration that rebuilds `article` or `article_content` must drop the triggers of that table first, create them again afterwards and rebuild the index with `INSERT INTO article_search (article_search) VALUES ('rebuild')`.
- A table that other tables point to cannot be rebuilt by dropping it in a migration: with foreign keys on, SQLite counts every row that pointed to it as a broken reference. Migration V22 shows the way: set the rows aside, empty the table, change it with `ALTER TABLE`, and write the rows again, with `PRAGMA defer_foreign_keys = ON`.

### `thread_summary`

The threads of a group, stored for the thread list ([ADR 0042](decisions/0042-stored-threads-of-a-group.md)). The key is `(newsgroup_id, thread_root_id)`. Every row can be computed again from the articles and their locations; the table holds nothing of its own.

| Column | Notes |
|---|---|
| `newsgroup_id` | FK `newsgroup`; the row goes with the group |
| `thread_root_id` | FK `article`: the thread root, which can be a stub. An article without a place yet is a thread of its own. The row goes with this article |
| `card_article_id` | FK `article`: the card article of the thread in this group ([spec 006](../specs/006-threading/spec.md)). The row goes with this article |
| `card_number` | The article number of the card article in the group, for the date view |
| `card_date` | The date of the card article; the lowest number there is when it has none |
| `message_count` | The non-stub articles of the thread located in the group |
| `latest_activity` | The newest date among those articles; the lowest number there is when none has a date |

- Indexes, each beginning with the group: by `latest_activity`, by `card_date`, and by `message_count` with `latest_activity`. They are the orders of the thread list ([spec 008](../specs/008-discussion-view/spec.md)).
- The code keeps the rows, in the transaction that changes the articles: the rows of the threads that changed are deleted and computed again. A row is never changed in part.
- No unread count and nothing of the ignore rules is stored. Both are applied when the list is read.
- A missing date is stored as the lowest 64-bit number. In SQL it must be written as `-9223372036854775807 - 1` or passed as a bind value: SQLite reads the number itself as a floating-point value.
- `app_setting` has the key `thread_summary.built_by`: the version of Wardroom that built the rows last, or `migration`. With another version at the start, the rows of all groups are built again in the background.

### `article_location`

Where an article appears. Unique on `(newsgroup_id, article_number)` and on `(newsgroup_id, article_id)`.

| Column | Notes |
|---|---|
| `newsgroup_id` | FK `newsgroup` |
| `article_number` | Server- and group-specific |
| `article_id` | FK `article` |
| `expired_at` | Set when the number falls below the server's low watermark |
| `unread` | True while the article is unread in the group ([ADR 0038](decisions/0038-read-state-on-the-article-location.md)) |

The read state of an article is the `unread` of its locations:

- An index holds the unread locations only, by group: `(newsgroup_id) WHERE unread = 1`. The unread counts and the "new" markers read it. A query writes the condition as `unread = 1`, or SQLite does not use the index.
- Marking an article as read or unread writes all its locations in one statement, so they agree. Nothing else enforces it.
- A new location of an article that has locations already gets their read state.
- An article without a location counts as read. A stub has no location.

### `ignore_rule`

An author or thread the owner ignores ([spec 010](../specs/010-ignoring/spec.md)), a group ([spec 022](../specs/022-group-list-filters-and-paging/spec.md)) or a word in subjects ([spec 023](../specs/023-ignored-subject-words/spec.md)). Unique on `(kind, value, newsgroup_id)`, with all groups counted as one value. Migrations create `GROUP` rules for eight groups that are ignored by default (spec 022).

| Column | Notes |
|---|---|
| `kind` | `AUTHOR`, `THREAD`, `GROUP`, `SUBJECT` |
| `value` | Author key; the `Message-ID` of the thread root when the rule was created; the group name; or the word, normalized like `article.subject_words` |
| `label` | Display name, thread subject, group name, or the word as it was typed, for the settings page |
| `created_at` | |
| `newsgroup_id` | FK `newsgroup`, nullable; set only for a `SUBJECT` rule of one group. The rule is deleted with the group when its server is removed |

### `app_setting`

Instance-wide settings as key-value pairs, editable on the settings page.

| Key | Default |
|---|---|
| `sync.interval_minutes` | 15 |
| `sync.group_list_interval_hours` | 24 ([ADR 0020](decisions/0020-scheduled-group-list-refresh.md)) |
| `sync.initial_depth` | 500 ([ADR 0019](decisions/0019-initial-sync-depth-instance-only.md)) |
| `cache.max_size_gb` | 5 ([ADR 0023](decisions/0023-cache-size-limit.md)) |
| `cache.limit_enabled` | `true` ([ADR 0034](decisions/0034-cache-size-limit-can-be-switched-off.md)) |
| `groups.hide_binary_groups` | `true` ([spec 022](../specs/022-group-list-filters-and-paging/spec.md)) |
| `update.check_enabled` | `true` ([spec 025](../specs/025-update-hint/spec.md)) |

Two keys are not settings and are not shown on the settings page:

- `app.version`: the version of Wardroom that used the database last. Wardroom writes it at every start and uses it to name the backup before an update ([ADR 0032](decisions/0032-application-version-in-backup-names.md)). While an update is not finished, `(unfinished update from schema N)` follows the version. A start that finds this uses the backup that exists and writes no other one, so an update that fails again and again does not fill the disk.
- `update.dismissed_version`: the version whose update hint the owner dismissed, for example `1.1.0`. It has no default ([spec 025](../specs/025-update-hint/spec.md)).

## Lifecycle rules

- **Unsubscribe** deletes the subscription and the group's synchronized ranges, and returns. The rest is removed in the background, a batch of threads at a time, each batch in one transaction ([ADR 0043](decisions/0043-articles-of-an-unsubscribed-group-are-removed-in-the-background.md)):
  1. the group's article locations, and with them the read state of their articles in the group;
  2. articles without any remaining location, and the stubs of every thread that had an article in the group, except articles posted from another group that are still waiting for their location ([spec 009](../specs/009-article-posting/spec.md));
  3. then the threads that had an article in the group are recomputed, recreating stubs that are still referenced by remaining articles. Threads without an article in the group are not touched.

  Crossposted articles with a location in another subscribed group are kept. The `newsgroup` row stays, as part of the group list.
- **A group that is being removed** is a group that is not subscribed and still has locations, or articles the owner posted from it that have no location. Nothing else marks it. It cannot be subscribed to until the removal is done. The removal goes on at the start of Wardroom when it was interrupted.
- **An article without any location** that is not waiting for one, such as a stub that was filled in when it was read, is removed by the same job: after an unsubscribe and at the start.
- **A renumbered group** ([spec 005](../specs/005-article-synchronization/spec.md)) loses its locations, their articles and its ranges in one transaction, with steps 1 to 3 for the whole group; the subscription stays.
- **Stored threads** (`thread_summary`) follow every change of the articles of a thread in a group: a new or removed location, another thread root, a stub that is filled in. The removal after an unsubscribe deletes the rows of the group with its threads. Reading and marking change nothing there ([ADR 0042](decisions/0042-stored-threads-of-a-group.md)).
- **Server expiry** marks locations expired; cached content stays readable until the cache size limit removes it.
- **Cache size limit** deletes the cached content (the row in `article_content`) of the oldest articles when the database exceeds `cache.max_size_gb`; metadata, threads and read state stay ([ADR 0023](decisions/0023-cache-size-limit.md)). With `cache.limit_enabled` off, nothing is deleted ([ADR 0034](decisions/0034-cache-size-limit-can-be-switched-off.md)).
- **Group removed from the server** sets `removed_at`; subscriptions and cache are kept.
- **Account creation** deletes all sessions and the NNTP username and password, setting the server's authentication to `NONE` ([ADR 0017](decisions/0017-password-reset.md)).
- **Server removal** deletes the server and everything that belongs to it: groups, subscriptions, article locations with their read state, and articles without remaining locations ([spec 002](../specs/002-nntp-server-configuration/spec.md)).
