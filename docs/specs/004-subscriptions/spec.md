# 004. Subscriptions

- Status: Accepted
- Date: 2026-11-18
- Related: brief §3.3, [UI concept](../../product/ui-concept.md), [ADR 0012](../../architecture/decisions/0012-data-model.md), [ADR 0013](../../architecture/decisions/0013-synchronization-and-caching.md), [ADR 0018](../../architecture/decisions/0018-no-user-reference-in-mvp.md), [ADR 0019](../../architecture/decisions/0019-initial-sync-depth-instance-only.md), [ADR 0038](../../architecture/decisions/0038-read-state-on-the-article-location.md), [ADR 0039](../../architecture/decisions/0039-first-synchronization-arrives-read.md), [ADR 0040](../../architecture/decisions/0040-unread-counts-stop-at-500.md), [spec 003](../003-newsgroup-discovery/spec.md)

## Scope

Subscribing and unsubscribing, the subscription list in the sidebar, and marking a group as read. How overviews are synchronized, including the first synchronization and the synchronization settings, is covered by the article synchronization specification.

## User stories

- As the owner, I subscribe to a group with one click and see immediately that I am subscribed.
- As the owner, I see my subscribed groups in the sidebar with their unread counts.
- As the owner, I unsubscribe from a group I no longer read, and its cached data is removed.
- As the owner, I mark all articles in a group as read.
- As the owner, I still see and read a subscribed group after the server has removed it.

## Functional requirements

**Subscribing**

- With the subscribe toggle in a discover row or the group header ([UI concept](../../product/ui-concept.md#interaction-rules)). One click, no dialog.
- Subscribing starts the group's first synchronization immediately, in the background, with the instance's initial depth (ADR 0019). Its articles arrive read, so a new group starts without unread articles (ADR 0039).
- Subscribing to an already subscribed group has no effect, also when the server has removed the group since.
- Removed groups that are not subscribed cannot be subscribed to.

**Subscription list (sidebar)**

- All subscribed groups, alphabetically by name.
- Each entry shows the group icon ([Group Icons](../../product/group-icons.md)), the name, the unread count, and status icons: synchronization running, last synchronization failed (with the error on hover), removed from the server.
- Clicking an entry opens the group view.
- The list refreshes every 30 seconds, and every 2 seconds while a synchronization is running.

**Unread count**

- The number of articles with an unread location in the group (ADR 0038). Stubs have no location and do not count. Articles whose location has expired on the server still count, because their cached content stays readable. Ignored articles and the articles of hidden threads do not count ([spec 010](../010-ignoring/spec.md)).
- The count stops at 500. A group with more unread articles shows "500+" (ADR 0040).

**Badges**

- Moderated groups and groups that do not allow posting carry a badge in the group header and in discover rows.

**Unsubscribing**

- With the same toggle. A confirmation dialog states that the group's cached articles and read state will be deleted.
- Unsubscribing removes the subscription at once. The articles of the group are removed in the background ([data model](../../architecture/data-model.md#lifecycle-rules), [ADR 0043](../../architecture/decisions/0043-articles-of-an-unsubscribed-group-are-removed-in-the-background.md)). Crossposted articles that are still located in another subscribed group are kept.
- Until its articles are removed, the group cannot be subscribed to again. This takes a moment, and about a minute for a very large group. The toggle then shows the message it shows when subscribing failed.
- Unsubscribing from the group view opens the discover view.

**Mark all as read**

- In the group header. Marks every non-stub article located in the group as read, without confirmation.
- Crossposts are marked read in all groups: all locations of an article are marked together (ADR 0038).

**Removed groups**

- A subscribed group that the server no longer lists stays subscribed and in the sidebar, marked as removed. Its cached articles stay readable; synchronization of it fails and is shown as such.

## API contracts

All endpoints require a session and the CSRF token for state-changing requests ([spec 001](../001-user-authentication/spec.md)). Errors use Problem Details (RFC 9457).

| Method and path | Request | Responses |
|---|---|---|
| `GET /api/subscriptions` | | `200` list of subscriptions |
| `PUT /api/groups/{id}/subscription` | | `204` subscribed (also if already subscribed, even when the group is removed); `404` unknown group; `409` group removed and not subscribed, or its articles are still being removed after an unsubscribe |
| `DELETE /api/groups/{id}/subscription` | | `204` unsubscribed (also if not subscribed); `404` unknown group |
| `POST /api/groups/{id}/mark-all-read` | | `204`; `404` unknown group; `409` not subscribed |

**Subscription**

```json
{
  "groupId": 42,
  "serverId": 1,
  "name": "comp.lang.java.programmer",
  "description": "Programming in the Java language.",
  "postingStatus": "ALLOWED",
  "removed": false,
  "unreadCount": 12,
  "moreUnread": false,
  "sync": { "running": false, "lastSyncedAt": 1795000000000, "error": null }
}
```

`unreadCount` is at most 500. `moreUnread` is `true` when the group has more unread articles than that (ADR 0040).

`description` is `null` when the server gave none. The frontend needs it for the group icon, which is derived from name and description ([Group Icons](../../product/group-icons.md)); so a group has the same icon in the sidebar and in the discover view.

The `subscribed` flag in the group list of [spec 003](../003-newsgroup-discovery/spec.md) uses the same data.

## Technical design

- Subscribing stores the subscription and then hands the group to the synchronization job; the request does not wait for the synchronization.
- Unsubscribing deletes the subscription and the synchronized ranges in one transaction. A job removes the articles afterwards, a batch of threads at a time, each batch in one transaction ([ADR 0043](../../architecture/decisions/0043-articles-of-an-unsubscribed-group-are-removed-in-the-background.md)). The job runs after an unsubscribe and at the start.
- Synchronization and unsubscribe of the same group never run at the same time. Unsubscribing cancels a running synchronization of the group and runs after the current batch. A group that is not subscribed is not synchronized, so the job has its articles to itself.
- Mark all as read clears `unread` on every location of the unread articles of the group, in one statement.
- Unread counts are computed by query from the index of the unread locations (ADR 0038), up to 501 per group. The count reads the articles themselves only for the kinds of ignore rules that exist: an ignored author, an ignored thread, an ignored word (ADR 0040).

## Data model changes

- `subscription.initial_sync_depth` is removed (ADR 0019). `subscription` holds only `newsgroup_id`, unique.
- The table `read_state` is replaced by the column `article_location.unread` and its index (ADR 0038).

## Error handling

| Situation | Behavior |
|---|---|
| Unknown group ID | `404` |
| Subscribing to a removed group that is not subscribed | `409` |
| Subscribing to a group whose articles are still being removed | `409` |
| Wardroom stops while articles are being removed | The removal goes on at the next start |
| Mark all as read on a group that is not subscribed | `409` |
| First synchronization fails | Subscription stays; the sidebar shows the failure icon with the error |
| Unsubscribe while the group is synchronizing | The synchronization is cancelled; the unsubscribe completes |

## Security considerations

- No sensitive data is involved. Group names from the server are displayed as text only.

## Testing requirements

Integration tests against a real SQLite database and the mock NNTP server (ADR 0008):

- Subscribing stores the subscription and starts the first synchronization; repeating it changes nothing.
- Subscribing to a removed group returns `409`; for a removed group that is subscribed already it returns `204`.
- Unsubscribing removes the group's locations, articles without remaining locations and their read state, and keeps crossposts located in another subscribed group.
- A group that was unsubscribed and still has articles is not in the subscription list and cannot be subscribed to (`409`); after the removal it can.
- The removal works in batches of whole threads, never touches a subscribed group, and goes on at the start.
- Unsubscribing during a running synchronization leaves no locations of the group behind.
- Unread count excludes stubs and read articles and includes expired locations.
- The unread count stops at 500 and `moreUnread` says that there are more, with and without ignore rules; articles that a rule leaves out do not use up the limit.
- The query of the unread count uses the index of the unread locations.
- Mark all as read marks every non-stub article of the group, including crossposts.
- A subscribed group that becomes removed stays in the subscription list with `removed: true`.

Frontend component tests:

- The toggle changes state immediately on subscribe and asks for confirmation on unsubscribe.

## Implementation tasks

1. Flyway migration for `subscription` and `read_state`.
2. Subscribe and unsubscribe endpoints, including the cleanup and coordination with synchronization.
3. Subscription list endpoint with unread counts and synchronization status.
4. Mark all as read endpoint.
5. Frontend: sidebar subscription list with group icons, large group icon in the group header, subscribe toggle, unsubscribe confirmation, badges, mark all as read.
