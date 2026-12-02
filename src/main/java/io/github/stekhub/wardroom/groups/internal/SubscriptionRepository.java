package io.github.stekhub.wardroom.groups.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.IGNORE_RULE;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;
import static io.github.stekhub.wardroom.jooq.Tables.SYNCED_RANGE;

import io.github.stekhub.wardroom.groups.SubscribedGroups.SubscribedGroup;
import io.github.stekhub.wardroom.groups.UnreadLocations;
import io.github.stekhub.wardroom.ignoring.IgnoreFilters;
import io.github.stekhub.wardroom.jooq.tables.Article;
import io.github.stekhub.wardroom.jooq.tables.ArticleLocation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Record2;
import org.jooq.Select;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Database access for subscriptions, and for what a subscription owns of the articles: locations with their read
 * state, and synchronized ranges (data model, lifecycle rules).
 */
@Repository
@RequiredArgsConstructor
class SubscriptionRepository {

    /** Up to this number the unread articles of a group are counted (ADR 0040). */
    static final int UNREAD_COUNT_LIMIT = 500;

    private static final int MAX_VALUES_PER_STATEMENT = 400;

    private static final Article CARD_ARTICLE = ARTICLE.as("card_article");

    private final DSLContext database;

    /**
     * A subscribed group as the sidebar shows it.
     *
     * @param description   {@code null} when the server gave none
     * @param removed       whether the server no longer lists the group
     * @param unreadCount   the unread articles of the group, without what the owner ignores (spec 010); at most
     *                      {@link #UNREAD_COUNT_LIMIT}
     * @param moreUnread    whether the group has more unread articles than {@code unreadCount} says
     * @param lastSyncedAt  the time of the last successful synchronization in milliseconds, or {@code null}
     * @param lastSyncError why the last synchronization failed, or {@code null}
     */
    record StoredSubscription(long groupId, long serverId, String name, String description,
                              PostingStatus postingStatus, boolean removed, int unreadCount, boolean moreUnread,
                              Long lastSyncedAt, String lastSyncError) {
    }

    /** What subscribing and unsubscribing need to know about a group. */
    record GroupState(boolean removed, boolean subscribed) {
    }

    /** @return the state of the group, or empty when no group has this ID */
    Optional<GroupState> findGroupState(long groupId) {
        return database.select(NEWSGROUP.REMOVED_AT, SUBSCRIPTION.ID)
                .from(NEWSGROUP)
                .leftJoin(SUBSCRIPTION).on(SUBSCRIPTION.NEWSGROUP_ID.eq(NEWSGROUP.ID))
                .where(NEWSGROUP.ID.eq((int) groupId))
                .fetchOptional(row -> new GroupState(row.value1() != null, row.value2() != null));
    }

    /** @return all subscribed groups, ordered by name */
    List<StoredSubscription> findAll() {
        // Only these kinds of rules need a look at the articles; a rule for a group does not (ADR 0040).
        List<Record2<String, Integer>> articleRules = database.select(IGNORE_RULE.KIND, IGNORE_RULE.NEWSGROUP_ID)
                .from(IGNORE_RULE)
                .where(IGNORE_RULE.KIND.in(IgnoreFilters.AUTHOR, IgnoreFilters.THREAD, IgnoreFilters.SUBJECT))
                .fetch();
        boolean authorRules = articleRules.stream().anyMatch(rule -> IgnoreFilters.AUTHOR.equals(rule.value1()));
        boolean threadRules = articleRules.stream().anyMatch(rule -> IgnoreFilters.THREAD.equals(rule.value1()));
        return database.select(NEWSGROUP.ID, NEWSGROUP.SERVER_ID, NEWSGROUP.NAME, NEWSGROUP.DESCRIPTION,
                        NEWSGROUP.POSTING_STATUS, NEWSGROUP.REMOVED_AT, NEWSGROUP.LAST_SYNCED_AT,
                        NEWSGROUP.LAST_SYNC_ERROR)
                .from(SUBSCRIPTION)
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(SUBSCRIPTION.NEWSGROUP_ID))
                .orderBy(NEWSGROUP.NAME)
                .fetch(row -> {
                    int groupId = row.value1();
                    // A rule for a word applies to all groups or to one (spec 023).
                    boolean subjectRules = articleRules.stream()
                            .anyMatch(rule -> IgnoreFilters.SUBJECT.equals(rule.value1())
                                    && (rule.value2() == null || rule.value2() == groupId));
                    int counted = countUnread(groupId, authorRules, threadRules, subjectRules);
                    return new StoredSubscription(groupId, row.value2(), row.value3(), row.value4(),
                            PostingStatus.valueOf(row.value5()), row.value6() != null,
                            Math.min(counted, UNREAD_COUNT_LIMIT), counted > UNREAD_COUNT_LIMIT, row.value7(),
                            row.value8());
                });
    }

    /**
     * The unread articles of a group that the owner does not ignore (spec 010), counted up to one above
     * {@link #UNREAD_COUNT_LIMIT}. Not counted are:
     *
     * <ul>
     * <li>articles by an ignored author,</li>
     * <li>the articles of an ignored thread,</li>
     * <li>the articles of a thread whose card article is by an ignored author, because the thread list hides
     * that thread,</li>
     * <li>the articles of a thread whose card article has an ignored word in its subject (spec 023), for the same
     * reason.</li>
     * </ul>
     *
     * <p>The count reads the index of the unread locations and stops one above the limit, so it costs as much as
     * the group has unread articles, and never much (ADR 0038, ADR 0040). The article of an unread location is
     * looked at only for the kinds of rules that exist.
     *
     * @param authorRules  whether a rule ignores an author
     * @param threadRules  whether a rule ignores a thread
     * @param subjectRules whether a rule ignores a word in the subjects of this group
     * @return the count, or {@link #UNREAD_COUNT_LIMIT} + 1 when the group has more
     */
    private int countUnread(int groupId, boolean authorRules, boolean threadRules, boolean subjectRules) {
        Condition unreadInGroup = ARTICLE_LOCATION.NEWSGROUP_ID.eq(groupId)
                .and(UnreadLocations.unread(ARTICLE_LOCATION));
        if (!authorRules && !threadRules && !subjectRules) {
            return database.fetchCount(DSL.selectOne()
                    .from(UnreadLocations.unreadLocationsOfGroup())
                    .where(unreadInGroup)
                    .limit(UNREAD_COUNT_LIMIT + 1));
        }
        // An article without a place yet is a thread of its own until it is threaded.
        Field<Integer> threadRootOfArticle = DSL.coalesce(ARTICLE.THREAD_ROOT_ID, ARTICLE.ID);
        Condition counted = DSL.noCondition();
        if (authorRules) {
            counted = counted
                    .andNot(IgnoreFilters.authorIgnored(ARTICLE.AUTHOR_KEY))
                    .andNot(IgnoreFilters.authorIgnored(
                            ofCardArticle(groupId, threadRootOfArticle, article -> article.AUTHOR_KEY)));
        }
        if (subjectRules) {
            counted = counted.andNot(IgnoreFilters.subjectIgnored(
                    ofCardArticle(groupId, threadRootOfArticle, article -> article.SUBJECT_WORDS), groupId));
        }
        if (threadRules) {
            counted = counted.andNot(IgnoreFilters.threadIgnored(threadRootOfArticle));
        }
        return database.fetchCount(DSL.selectOne()
                // A cross join keeps the order for SQLite: the unread locations first, then the article of each.
                .from(UnreadLocations.unreadLocationsOfGroup())
                .crossJoin(ARTICLE)
                .where(unreadInGroup)
                .and(ARTICLE.ID.eq(ARTICLE_LOCATION.ARTICLE_ID))
                .and(counted)
                .limit(UNREAD_COUNT_LIMIT + 1));
    }

    /**
     * A field of the card article of a thread in a group (spec 006, "A thread in a group"): the thread root when
     * it is located in the group, otherwise the oldest article of the thread there. For a row of {@code ARTICLE}
     * that is located in the group.
     *
     * <p>Nearly always the card article is the article itself or the thread root, which are found with one look
     * each. Only a thread whose root is not in the group needs all its articles.
     *
     * @param field picks the field from an article
     */
    private static <T> Field<T> ofCardArticle(int groupId, Field<Integer> threadRootId,
            Function<Article, Field<T>> field) {
        Article threadRoot = ARTICLE.as("thread_root_article");
        ArticleLocation rootLocation = ARTICLE_LOCATION.as("thread_root_location");
        Condition rootIsInGroup = DSL.exists(DSL.selectOne()
                .from(threadRoot)
                .crossJoin(rootLocation)
                .where(threadRoot.ID.eq(threadRootId))
                .and(threadRoot.IS_STUB.isFalse())
                .and(rootLocation.ARTICLE_ID.eq(threadRoot.ID))
                .and(rootLocation.NEWSGROUP_ID.eq(groupId)));
        ArticleLocation cardLocation = ARTICLE_LOCATION.as("card_location");
        Field<T> ofOldestInGroup = DSL.field(DSL.select(field.apply(CARD_ARTICLE))
                // A cross join keeps the order for SQLite: the few articles of the thread first, then the location
                // of each in the group. The other order would read every location of the group.
                .from(CARD_ARTICLE)
                .crossJoin(cardLocation)
                .where(CARD_ARTICLE.THREAD_ROOT_ID.eq(threadRootId).or(CARD_ARTICLE.ID.eq(threadRootId)))
                .and(CARD_ARTICLE.IS_STUB.isFalse())
                .and(cardLocation.ARTICLE_ID.eq(CARD_ARTICLE.ID))
                .and(cardLocation.NEWSGROUP_ID.eq(groupId))
                .orderBy(DSL.when(CARD_ARTICLE.DATE.isNull(), 1).otherwise(0),
                        CARD_ARTICLE.DATE,
                        cardLocation.ARTICLE_NUMBER)
                .limit(1));
        return DSL.when(ARTICLE.ID.eq(threadRootId), field.apply(ARTICLE))
                .when(rootIsInGroup, DSL.field(DSL.select(field.apply(threadRoot))
                        .from(threadRoot)
                        .where(threadRoot.ID.eq(threadRootId))))
                .otherwise(ofOldestInGroup);
    }

    /** @return the subscribed groups as the synchronization needs them, ordered by name */
    List<SubscribedGroup> findSubscribedGroups() {
        return database.select(NEWSGROUP.ID, NEWSGROUP.SERVER_ID, NEWSGROUP.NAME)
                .from(SUBSCRIPTION)
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(SUBSCRIPTION.NEWSGROUP_ID))
                .orderBy(NEWSGROUP.NAME)
                .fetch(row -> new SubscribedGroup(row.value1(), row.value2(), row.value3()));
    }

    /** @return the group, or empty when it is not subscribed or no group has this ID */
    Optional<SubscribedGroup> findSubscribedGroup(long groupId) {
        return database.select(NEWSGROUP.ID, NEWSGROUP.SERVER_ID, NEWSGROUP.NAME)
                .from(SUBSCRIPTION)
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(SUBSCRIPTION.NEWSGROUP_ID))
                .where(NEWSGROUP.ID.eq((int) groupId))
                .fetchOptional(row -> new SubscribedGroup(row.value1(), row.value2(), row.value3()));
    }

    /**
     * Stores the subscription. A group that is subscribed already stays as it is. What an earlier subscription
     * left about its synchronizations is cleared: the new one starts with a first synchronization.
     */
    void subscribe(long groupId) {
        int added = database.insertInto(SUBSCRIPTION, SUBSCRIPTION.NEWSGROUP_ID)
                .values((int) groupId)
                .onConflict(SUBSCRIPTION.NEWSGROUP_ID)
                .doNothing()
                .execute();
        if (added > 0) {
            database.update(NEWSGROUP)
                    .setNull(NEWSGROUP.LAST_SYNCED_AT)
                    .setNull(NEWSGROUP.LAST_SYNC_ERROR)
                    .where(NEWSGROUP.ID.eq((int) groupId))
                    .execute();
        }
    }

    void setWatermarks(long groupId, long lowWatermark, long highWatermark) {
        database.update(NEWSGROUP)
                .set(NEWSGROUP.LOW_WATERMARK, lowWatermark)
                .set(NEWSGROUP.HIGH_WATERMARK, highWatermark)
                .where(NEWSGROUP.ID.eq((int) groupId))
                .execute();
    }

    void setSynchronized(long groupId, long syncedAt) {
        database.update(NEWSGROUP)
                .set(NEWSGROUP.LAST_SYNCED_AT, syncedAt)
                .setNull(NEWSGROUP.LAST_SYNC_ERROR)
                .where(NEWSGROUP.ID.eq((int) groupId))
                .execute();
    }

    void setSynchronizationError(long groupId, String error) {
        database.update(NEWSGROUP)
                .set(NEWSGROUP.LAST_SYNC_ERROR, error)
                .where(NEWSGROUP.ID.eq((int) groupId))
                .execute();
    }

    /**
     * Removes the locations, the articles and the synchronized ranges of a group that stays subscribed: the server
     * has renumbered it (spec 005). To be called in one transaction.
     *
     * <p>Not solved yet: this is one transaction that reads every article of the database and deletes all articles
     * of the group, as unsubscribing did before ADR 0043. With millions of articles it holds up every other write
     * for minutes (docs/architecture/performance-measurements.md). To be dealt with when several servers or
     * imported sources are added; {@link GroupRemoval} shows the way in batches.
     */
    void removeArticles(long groupId) {
        deleteArticleData(DSL.select(NEWSGROUP.ID).from(NEWSGROUP).where(NEWSGROUP.ID.eq((int) groupId)));
    }

    /**
     * Deletes the subscription and the synchronized ranges of the group. Its locations and articles stay; they
     * are removed in the background ({@link GroupRemoval}, ADR 0043).
     */
    void unsubscribe(long groupId) {
        database.deleteFrom(SUBSCRIPTION).where(SUBSCRIPTION.NEWSGROUP_ID.eq((int) groupId)).execute();
        database.deleteFrom(SYNCED_RANGE).where(SYNCED_RANGE.NEWSGROUP_ID.eq((int) groupId)).execute();
    }

    /** A group is being removed while it is not subscribed and still has something of its own (ADR 0043). */
    private static Condition beingRemoved() {
        ArticleLocation postedLocation = ARTICLE_LOCATION.as("posted_location");
        return DSL.notExists(DSL.selectOne().from(SUBSCRIPTION).where(SUBSCRIPTION.NEWSGROUP_ID.eq(NEWSGROUP.ID)))
                .and(DSL.exists(DSL.selectOne().from(ARTICLE_LOCATION)
                                .where(ARTICLE_LOCATION.NEWSGROUP_ID.eq(NEWSGROUP.ID)))
                        // An article the owner posted from the group that never got a location (spec 009).
                        .or(DSL.exists(DSL.selectOne().from(ARTICLE)
                                .where(ARTICLE.POSTED_FROM_NEWSGROUP_ID.eq(NEWSGROUP.ID))
                                .andNotExists(DSL.selectOne().from(postedLocation)
                                        .where(postedLocation.ARTICLE_ID.eq(ARTICLE.ID))))));
    }

    /** @return the groups whose articles are still to be removed, lowest ID first */
    List<Long> findGroupsBeingRemoved() {
        return database.select(NEWSGROUP.ID)
                .from(NEWSGROUP)
                .where(beingRemoved())
                .orderBy(NEWSGROUP.ID)
                .fetch(row -> row.value1().longValue());
    }

    /** @return whether the group is not subscribed and its articles are still to be removed */
    boolean isBeingRemoved(long groupId) {
        return database.fetchExists(DSL.selectOne().from(NEWSGROUP)
                .where(NEWSGROUP.ID.eq((int) groupId))
                .and(beingRemoved()));
    }

    /**
     * @return some articles of a group that is being removed: articles located in it, or, when none is left,
     *         articles the owner posted from it that have no location. Empty when nothing is left
     */
    List<Long> findArticlesToRemove(long groupId, int limit) {
        List<Long> locatedArticleIds = database.select(ARTICLE_LOCATION.ARTICLE_ID)
                .from(ARTICLE_LOCATION)
                .where(ARTICLE_LOCATION.NEWSGROUP_ID.eq((int) groupId))
                .limit(limit)
                .fetch(row -> row.value1().longValue());
        if (!locatedArticleIds.isEmpty()) {
            return locatedArticleIds;
        }
        return database.select(ARTICLE.ID)
                .from(ARTICLE)
                .where(ARTICLE.POSTED_FROM_NEWSGROUP_ID.eq((int) groupId))
                .andNotExists(DSL.selectOne().from(ARTICLE_LOCATION)
                        .where(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID)))
                .limit(limit)
                .fetch(row -> row.value1().longValue());
    }

    /**
     * @return some articles that have no location and are not waiting for one: the owner did not post them. A
     *         stub that was filled in when it was read is one. This reads every article
     */
    List<Long> findArticlesWithoutLocation(int limit) {
        return database.select(ARTICLE.ID)
                .from(ARTICLE)
                .where(ARTICLE.IS_STUB.isFalse())
                .and(ARTICLE.POSTED_FROM_NEWSGROUP_ID.isNull())
                .andNotExists(DSL.selectOne().from(ARTICLE_LOCATION)
                        .where(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID)))
                .limit(limit)
                .fetch(row -> row.value1().longValue());
    }

    /** Deletes the locations of the articles in the group, and with them their read state there (ADR 0038). */
    void deleteLocations(long groupId, Collection<Long> articleIds) {
        for (List<Integer> part : parts(articleIds)) {
            database.deleteFrom(ARTICLE_LOCATION)
                    .where(ARTICLE_LOCATION.NEWSGROUP_ID.eq((int) groupId))
                    .and(ARTICLE_LOCATION.ARTICLE_ID.in(part))
                    .execute();
        }
    }

    /**
     * Deletes those of the articles that have no location left. An article the owner posted from another group
     * stays while it waits for its location there (spec 009).
     *
     * @param groupId the group the articles are removed from, or {@code null} when they are removed because they
     *                have no location at all
     * @return how many articles were deleted
     */
    int deleteArticlesWithoutLocation(Long groupId, Collection<Long> articleIds) {
        Condition notWaiting = groupId == null
                ? ARTICLE.POSTED_FROM_NEWSGROUP_ID.isNull()
                : ARTICLE.POSTED_FROM_NEWSGROUP_ID.isNull()
                        .or(ARTICLE.POSTED_FROM_NEWSGROUP_ID.eq(groupId.intValue()));
        int deleted = 0;
        for (List<Integer> part : parts(articleIds)) {
            deleted += database.deleteFrom(ARTICLE)
                    .where(ARTICLE.ID.in(part))
                    .and(ARTICLE.IS_STUB.isFalse())
                    .and(notWaiting)
                    .andNotExists(DSL.selectOne().from(ARTICLE_LOCATION)
                            .where(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID)))
                    .execute();
        }
        return deleted;
    }

    /**
     * Deletes the subscriptions, locations, articles and synchronized ranges of all groups of the server.
     *
     * <p>Not solved yet: this is one transaction over everything the server has, followed by a recomputation of
     * all threads. With millions of articles it holds up every other write for minutes
     * (docs/architecture/performance-measurements.md). To be dealt with when several servers or imported sources
     * are added. The direction (docs/open-questions.md): removing a server unsubscribes all its groups, and
     * {@link GroupRemoval} removes their articles in batches. The server and its groups have to stay, hidden,
     * until the last location is gone, because the locations point to them.
     */
    void deleteByServer(long serverId) {
        deleteGroupData(DSL.select(NEWSGROUP.ID).from(NEWSGROUP).where(NEWSGROUP.SERVER_ID.eq((int) serverId)));
    }

    /**
     * Marks every unread article of the group as read, in one statement. All locations of an article are marked,
     * so a crossposted article is read in its other groups as well (ADR 0038).
     *
     * @return how many locations were marked
     */
    int markAllRead(long groupId) {
        ArticleLocation marked = ARTICLE_LOCATION.as("marked_location");
        return database.update(marked)
                .set(marked.UNREAD, false)
                .where(UnreadLocations.unread(marked))
                .and(marked.ARTICLE_ID.in(DSL.select(ARTICLE_LOCATION.ARTICLE_ID)
                        .from(UnreadLocations.unreadLocationsOfGroup())
                        .where(ARTICLE_LOCATION.NEWSGROUP_ID.eq((int) groupId))
                        .and(UnreadLocations.unread(ARTICLE_LOCATION))))
                .execute();
    }

    private void deleteGroupData(Select<Record1<Integer>> groupIds) {
        database.deleteFrom(SUBSCRIPTION).where(SUBSCRIPTION.NEWSGROUP_ID.in(groupIds)).execute();
        deleteArticleData(groupIds);
    }

    private void deleteArticleData(Select<Record1<Integer>> groupIds) {
        database.deleteFrom(ARTICLE_LOCATION).where(ARTICLE_LOCATION.NEWSGROUP_ID.in(groupIds)).execute();
        // The read state went with the locations (ADR 0038). An article the owner posted from another group stays
        // while it waits for its location there (spec 009).
        database.deleteFrom(ARTICLE)
                .where(ARTICLE.IS_STUB.isFalse())
                .and(ARTICLE.POSTED_FROM_NEWSGROUP_ID.isNull().or(ARTICLE.POSTED_FROM_NEWSGROUP_ID.in(groupIds)))
                .andNotExists(DSL.selectOne().from(ARTICLE_LOCATION)
                        .where(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID)))
                .execute();
        database.deleteFrom(SYNCED_RANGE).where(SYNCED_RANGE.NEWSGROUP_ID.in(groupIds)).execute();
    }

    /** SQLite takes a limited number of values in one statement; lists of IDs are split into parts. */
    private static List<List<Integer>> parts(Collection<Long> values) {
        List<Integer> all = values.stream().map(Long::intValue).distinct().toList();
        List<List<Integer>> parts = new ArrayList<>();
        for (int start = 0; start < all.size(); start += MAX_VALUES_PER_STATEMENT) {
            parts.add(all.subList(start, Math.min(start + MAX_VALUES_PER_STATEMENT, all.size())));
        }
        return parts;
    }
}
