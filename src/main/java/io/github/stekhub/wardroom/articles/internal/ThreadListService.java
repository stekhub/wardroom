package io.github.stekhub.wardroom.articles.internal;

import io.github.stekhub.wardroom.articles.internal.ArticleFailures.GroupNotFoundException;
import io.github.stekhub.wardroom.articles.internal.ArticleFailures.GroupNotSubscribedException;
import io.github.stekhub.wardroom.articles.internal.ArticleFailures.ThreadNotFoundException;
import io.github.stekhub.wardroom.articles.internal.ThreadListRepository.ListedRange;
import io.github.stekhub.wardroom.articles.internal.ThreadListRepository.ThreadArticle;
import io.github.stekhub.wardroom.articles.internal.ThreadListRepository.ThreadCard;
import io.github.stekhub.wardroom.groups.SubscribedGroups;
import io.github.stekhub.wardroom.platform.FieldValidationException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The thread list of a group, the thread page and "mark thread as read" (spec 008). */
@Service
@RequiredArgsConstructor
class ThreadListService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    /** Replies to the same parent: by date, oldest first; without a date, by article number in the group. */
    private static final Comparator<ThreadArticle> AMONG_REPLIES = Comparator
            .comparing(ThreadArticle::date, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(ThreadArticle::numberInGroup, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(ThreadArticle::articleId);

    private final ThreadListRepository threadListRepository;
    private final ThreadRepository threadRepository;
    private final SubscribedGroups subscribedGroups;

    /**
     * One page of thread cards.
     *
     * @param nextCursor            where the next page begins, or {@code null} when this is the last one
     * @param rangeId               the synchronized range the list shows, or {@code null} when the group has none
     * @param lowWatermarkReached   whether nothing older than the range can be loaded
     * @param highWatermarkReached  whether nothing newer than the range can be loaded
     */
    record ThreadPage(List<Card> items, String nextCursor, Long rangeId, boolean lowWatermarkReached,
                      boolean highWatermarkReached) {
    }

    /** A thread card. All text in it is untrusted. */
    record Card(long rootId, long cardArticleId, String subject, String from, String authorKey, Long date,
                String excerpt, int messageCount, Long latestActivity, int unreadCount) {
    }

    /**
     * A thread as its page shows it: the articles in display order.
     *
     * @param ignoreRuleIds the rules that ignore the thread; empty when it is not ignored (spec 010)
     * @param ignoredWord   the ignored word that hides the thread in the lists of the group, as the owner typed
     *                      it, or {@code null} (spec 023)
     */
    record ThreadView(long rootId, List<Long> ignoreRuleIds, String ignoredWord, List<Entry> articles) {
    }

    /**
     * An article or stub of a thread.
     *
     * @param depth         how many articles lie between it and the thread root, the root being 0
     * @param ignoredAuthor whether the owner ignores the author (spec 010)
     * @param otherGroup    the group it was posted to, when it is not located in the group of the page
     * @param sent          whether the owner posted it from the group of the page and the server does not list it
     *                      there yet (spec 009)
     */
    record Entry(long id, Long parentId, int depth, boolean stub, String subject, String from, String authorKey,
                 boolean ignoredAuthor, Long date, boolean read, String otherGroup, boolean sent) {
    }

    /**
     * @param sort    {@code newest}, {@code oldest}, {@code activity}, {@code discussed} or
     *                {@code least-discussed}; {@code null} for the default
     * @param until   an ISO 8601 instant for a date view, or {@code null}
     * @param rangeId the range of a date view; required with {@code until}
     * @param cursor  the cursor of the page before, or {@code null}
     * @param limit   how many cards, or {@code null} for the default
     * @throws GroupNotFoundException   when the group is unknown or not subscribed
     * @throws FieldValidationException when a parameter is invalid
     */
    ThreadPage threads(long groupId, String sort, String until, Long rangeId, String cursor, Integer limit) {
        if (subscribedGroups.find(groupId).isEmpty()) {
            throw new GroupNotFoundException();
        }
        int cardLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (cardLimit < 1 || cardLimit > MAX_LIMIT) {
            throw new FieldValidationException("limit", "The limit must be between 1 and " + MAX_LIMIT + ".");
        }
        ListQuery listQuery = listQuery(groupId, sort, until, rangeId);
        ThreadOrder order = listQuery.order();
        ListedRange range = listQuery.range();
        ThreadCursor threadCursor = cursor == null ? null : ThreadCursor.decode(cursor, order).orElseThrow(
                () -> new FieldValidationException("cursor", "This is not a cursor of this list."));

        // One card more than asked for tells whether another page follows.
        List<ThreadCard> threadCards = threadListRepository.findCards(groupId, order, listQuery.untilMillis(),
                listQuery.rangeFilter(), threadCursor, cardLimit + 1);
        String nextCursor = null;
        if (threadCards.size() > cardLimit) {
            threadCards = threadCards.subList(0, cardLimit);
            ThreadCard lastCard = threadCards.getLast();
            nextCursor = new ThreadCursor(order, lastCard.firstKey(), lastCard.secondKey(), lastCard.threadRootId())
                    .encode();
        }
        List<Card> cards = threadCards.stream()
                .map(threadCard -> new Card(threadCard.threadRootId(), threadCard.cardArticleId(),
                        threadCard.subject(), threadCard.from(), threadCard.authorKey(), threadCard.date(),
                        Excerpt.of(threadCard.textStart()), threadCard.messageCount(), threadCard.latestActivity(),
                        threadCard.unreadCount()))
                .toList();
        return new ThreadPage(cards, nextCursor, range == null ? null : range.rangeId(),
                range != null && range.atLowWatermark(), range != null && range.newest());
    }

    /**
     * The next thread of the list with an unread article (spec 014), in the order and with the filters of the list
     * that {@link #threads} returns for the same parameters.
     *
     * @param after an article of the current thread; the search begins after that thread. {@code null} begins at the
     *              top. When the list does not show the thread, the search begins at the top as well
     * @return the root of that thread, the ID its page is opened with; empty when no thread after it has an unread
     *         article
     * @throws GroupNotFoundException   when the group is unknown or not subscribed
     * @throws FieldValidationException when a parameter is invalid
     */
    Optional<Long> nextUnreadThread(long groupId, String sort, Long after, String until, Long rangeId) {
        if (subscribedGroups.find(groupId).isEmpty()) {
            throw new GroupNotFoundException();
        }
        ListQuery listQuery = listQuery(groupId, sort, until, rangeId);
        ThreadCursor threadCursor = null;
        if (after != null) {
            // An ID no row can have is refused, instead of being read as another one.
            long threadRootId = Optional.of(after)
                    .filter(articleId -> articleId >= 1 && articleId <= Integer.MAX_VALUE)
                    .flatMap(threadRepository::findThreadRootId)
                    .orElseThrow(() -> new FieldValidationException("after", "No article has this ID."));
            threadCursor = threadListRepository.findCardOfThread(groupId, listQuery.order(),
                            listQuery.untilMillis(), listQuery.rangeFilter(), threadRootId)
                    .map(card -> new ThreadCursor(listQuery.order(), card.firstKey(), card.secondKey(),
                            card.threadRootId()))
                    .orElse(null);
        }
        return threadListRepository.findNextUnreadCard(groupId, listQuery.order(), listQuery.untilMillis(),
                        listQuery.rangeFilter(), threadCursor)
                .map(ThreadCard::threadRootId);
    }

    /**
     * The order and the limits of a thread list.
     *
     * @param untilMillis the date of a date view, or {@code null}
     * @param range       the range the list shows, or {@code null} when the group has none
     * @param rangeFilter the range the cards must lie in: the range of a date view, otherwise {@code null}
     */
    private record ListQuery(ThreadOrder order, Long untilMillis, ListedRange range, ListedRange rangeFilter) {
    }

    private ListQuery listQuery(long groupId, String sort, String until, Long rangeId) {
        if (until != null && sort != null) {
            throw new FieldValidationException("sort", "A list up to a date has no sort order.");
        }
        if (until == null) {
            if (rangeId != null) {
                throw new FieldValidationException("rangeId", "A range can only be given with a date.");
            }
            return new ListQuery(orderOf(sort), null, threadListRepository.findNewestRange(groupId).orElse(null),
                    null);
        }
        long untilMillis = millisOf(until);
        if (rangeId == null) {
            throw new FieldValidationException("rangeId", "A list up to a date needs the range of the jump.");
        }
        ListedRange range = threadListRepository.findRange(groupId, rangeId).orElseThrow(
                () -> new FieldValidationException("rangeId", "The group has no such range."));
        return new ListQuery(ThreadOrder.UNTIL_DATE, untilMillis, range, range);
    }

    /**
     * @param articleId any article or stub of the thread
     * @throws GroupNotFoundException  when the group is unknown or not subscribed
     * @throws ThreadNotFoundException when no article has this ID, or its thread has no article in the group
     */
    ThreadView thread(long groupId, long articleId) {
        if (subscribedGroups.find(groupId).isEmpty()) {
            throw new GroupNotFoundException();
        }
        long threadRootId = threadRootInGroup(groupId, articleId);
        return new ThreadView(threadRootId, threadListRepository.findIgnoreRuleIds(threadRootId),
                threadListRepository.findIgnoredWord(threadRootId, groupId).orElse(null),
                inDisplayOrder(threadRootId, threadListRepository.findThreadArticles(threadRootId, groupId)));
    }

    /**
     * Marks the unread articles of the thread that are located in the group as read.
     *
     * @throws GroupNotFoundException      when no group has this ID
     * @throws GroupNotSubscribedException when the group is not subscribed
     * @throws ThreadNotFoundException     when no article has this ID, or its thread has no article in the group
     */
    void markThreadRead(long groupId, long articleId) {
        if (!subscribedGroups.exists(groupId)) {
            throw new GroupNotFoundException();
        }
        if (subscribedGroups.find(groupId).isEmpty()) {
            throw new GroupNotSubscribedException();
        }
        threadListRepository.markThreadRead(threadRootInGroup(groupId, articleId), groupId,
                System.currentTimeMillis());
    }

    /** @return the root of the thread of the article, when the group shows this thread */
    private long threadRootInGroup(long groupId, long articleId) {
        long threadRootId = threadRepository.findThreadRootId(articleId).orElseThrow(ThreadNotFoundException::new);
        boolean shownInGroup = threadListRepository.findThreadArticles(threadRootId, groupId).stream()
                // A discussion the owner just started has only the article that waits for its location.
                .anyMatch(threadArticle -> !threadArticle.stub()
                        && (threadArticle.numberInGroup() != null || threadArticle.sent()));
        if (!shownInGroup) {
            throw new ThreadNotFoundException();
        }
        return threadRootId;
    }

    /** The root first, then each article followed by its replies (spec 006, "Order within a thread"). */
    private static List<Entry> inDisplayOrder(long threadRootId, List<ThreadArticle> threadArticles) {
        Set<Long> articleIds = new HashSet<>();
        threadArticles.forEach(threadArticle -> articleIds.add(threadArticle.articleId()));
        Map<Long, List<ThreadArticle>> repliesByParentId = new HashMap<>();
        List<ThreadArticle> topArticles = new ArrayList<>();
        for (ThreadArticle threadArticle : threadArticles) {
            Long parentId = threadArticle.parentId();
            if (threadArticle.articleId() == threadRootId || parentId == null || !articleIds.contains(parentId)) {
                topArticles.add(threadArticle);
            } else {
                repliesByParentId.computeIfAbsent(parentId, id -> new ArrayList<>()).add(threadArticle);
            }
        }
        // The thread root comes first; anything else without a parent in the thread follows it.
        topArticles.sort(Comparator.comparing((ThreadArticle threadArticle) ->
                threadArticle.articleId() != threadRootId).thenComparing(AMONG_REPLIES));

        List<Entry> entries = new ArrayList<>(threadArticles.size());
        Set<Long> placedIds = new HashSet<>();
        // A stack and no recursion: a thread can be thousands of replies deep.
        Deque<Placed> waiting = new ArrayDeque<>();
        for (ThreadArticle topArticle : topArticles.reversed()) {
            waiting.push(new Placed(topArticle, 0, null));
        }
        while (!waiting.isEmpty()) {
            Placed placed = waiting.pop();
            ThreadArticle threadArticle = placed.threadArticle();
            // Stored links never form a cycle; an article is still placed only once.
            if (!placedIds.add(threadArticle.articleId())) {
                continue;
            }
            entries.add(new Entry(threadArticle.articleId(), placed.parentId(), placed.depth(),
                    threadArticle.stub(), threadArticle.subject(), threadArticle.from(),
                    threadArticle.authorKey(), threadArticle.ignoredAuthor(), threadArticle.date(),
                    threadArticle.read(), threadArticle.otherGroup(), threadArticle.sent()));
            List<ThreadArticle> replies = repliesByParentId.get(threadArticle.articleId());
            if (replies == null) {
                continue;
            }
            replies.sort(AMONG_REPLIES);
            for (ThreadArticle reply : replies.reversed()) {
                waiting.push(new Placed(reply, placed.depth() + 1, threadArticle.articleId()));
            }
        }
        return entries;
    }

    /** An article with its place on the thread page. */
    private record Placed(ThreadArticle threadArticle, int depth, Long parentId) {
    }

    private static ThreadOrder orderOf(String sort) {
        if (sort == null) {
            return ThreadOrder.ACTIVITY;
        }
        return switch (sort) {
            case "newest" -> ThreadOrder.NEWEST;
            case "oldest" -> ThreadOrder.OLDEST;
            case "activity" -> ThreadOrder.ACTIVITY;
            case "discussed" -> ThreadOrder.DISCUSSED;
            case "least-discussed" -> ThreadOrder.LEAST_DISCUSSED;
            default -> throw new FieldValidationException("sort",
                    "The sort order must be newest, oldest, activity, discussed or least-discussed.");
        };
    }

    private static long millisOf(String until) {
        try {
            return Instant.parse(until).toEpochMilli();
        } catch (DateTimeParseException | ArithmeticException e) {
            throw new FieldValidationException("until", "The date must be an ISO 8601 instant.");
        }
    }
}
