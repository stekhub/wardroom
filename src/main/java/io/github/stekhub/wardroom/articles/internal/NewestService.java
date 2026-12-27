package io.github.stekhub.wardroom.articles.internal;

import io.github.stekhub.wardroom.articles.internal.NewestRepository.NewestArticle;
import io.github.stekhub.wardroom.platform.FieldValidationException;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The newest articles of all subscribed groups, page by page (spec 021). Reading the list marks nothing as read. */
@Service
@RequiredArgsConstructor
class NewestService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    /**
     * An article dated later than this from now is left out: its date is wrong, and it would stay at the top of the
     * list. A day covers every time zone and a clock that is a little off.
     */
    static final Duration ACCEPTED_FUTURE = Duration.ofDays(1);

    private final NewestRepository newestRepository;
    private final InstantSource clock;

    /**
     * An entry of the list.
     *
     * @param threadArticleId the ID the thread page is opened with
     * @param excerpt         the beginning of the text as on a thread card; {@code null} without cached text
     */
    record Entry(long articleId, long groupId, String groupName, long threadArticleId, String subject,
                 String author, String authorKey, long date, boolean unread, String excerpt) {
    }

    /** @param nextCursor to be sent as cursor for the next page; {@code null} on the last page */
    record EntryPage(List<Entry> entries, String nextCursor) {
    }

    /**
     * @param cursor the {@code nextCursor} of the page before, or {@code null}
     * @param limit  how many articles, or {@code null} for the default
     * @throws FieldValidationException when a parameter is invalid
     */
    EntryPage newest(String cursor, Integer limit) {
        int pageLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (pageLimit < 1 || pageLimit > MAX_LIMIT) {
            throw new FieldValidationException("limit", "The limit must be between 1 and " + MAX_LIMIT + ".");
        }
        NewestCursor after = cursor == null ? null : NewestCursor.decode(cursor).orElseThrow(
                () -> new FieldValidationException("cursor", "This is not a cursor of this list."));
        long latestDate = clock.instant().plus(ACCEPTED_FUTURE).toEpochMilli();

        // One more than the page shows whether another page follows.
        List<NewestArticle> found = newestRepository.find(latestDate, after, pageLimit + 1);
        boolean more = found.size() > pageLimit;
        List<NewestArticle> shown = more ? found.subList(0, pageLimit) : found;
        if (shown.isEmpty()) {
            return new EntryPage(List.of(), null);
        }
        Map<Integer, String> groupNames = newestRepository.groupNames(
                shown.stream().map(NewestArticle::groupId).distinct().toList());
        List<Entry> entries = shown.stream()
                // A group that was removed between the two queries has no name any more; its articles go with it.
                .filter(newestArticle -> groupNames.containsKey(newestArticle.groupId()))
                .map(newestArticle -> new Entry(newestArticle.articleId(), newestArticle.groupId(),
                        groupNames.get(newestArticle.groupId()), newestArticle.threadRootId(),
                        newestArticle.subject(), newestArticle.from(), newestArticle.authorKey(),
                        newestArticle.date(), newestArticle.unread(), Excerpt.of(newestArticle.textStart())))
                .toList();
        NewestArticle last = shown.getLast();
        return new EntryPage(entries, more ? new NewestCursor(last.date(), last.articleId()).encode() : null);
    }
}
