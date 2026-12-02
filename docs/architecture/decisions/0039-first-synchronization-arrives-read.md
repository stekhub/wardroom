# 0039. The articles of a first synchronization arrive read

- Status: Accepted
- Date: 2026-12-01
- Supersedes: "Articles from the first synchronization are therefore unread" in [ADR 0012](0012-data-model.md); the first synchronization in the last point of the decision of [ADR 0022](0022-older-articles-arrive-read.md)

## Context

The first synchronization of a newly subscribed group fetches the newest 500 overviews, or as many as `sync.initial_depth` says. Until now they were unread. A new group therefore started with up to 500 unread articles, although nothing in it is new: the owner has just arrived. The unread count is meant to show what came in since the last visit.

ADR 0022 already stores the articles of "load older discussions" and of a jump to date as read, for the same reason.

## Decision

- The articles that a first synchronization stores are read. A first synchronization is the synchronization of a group that has no synchronized range: after subscribing, and after the server has renumbered the group.
- This also applies to a stub that the first synchronization turns into a normal article.
- An article that was already stored keeps its read state ([ADR 0038](0038-read-state-on-the-article-location.md)): a crosspost that is unread in another subscribed group is unread in the new group as well.
- Every later synchronization of the group stores new articles as unread, as before: the background synchronization and the refresh button.

## Consequences

- A newly subscribed group shows no unread count and no "new" markers. They appear with the first article that arrives afterwards.
- `N` does not stop in a newly subscribed group ([spec 014](../../specs/014-next-unread-and-mark-as-unread/spec.md)).
- A first synchronization that is interrupted continues as a later synchronization and stores the rest as unread. This is accepted: it is rare, and "Mark all as read" clears it.
- After a renumbering, the group no longer shows every article as unread. The read state from before is still lost, as [spec 005](../../specs/005-article-synchronization/spec.md) says: an article the owner had not read yet is now read.
