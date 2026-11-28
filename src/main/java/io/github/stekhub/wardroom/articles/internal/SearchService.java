package io.github.stekhub.wardroom.articles.internal;

import io.github.stekhub.wardroom.articles.internal.SearchRepository.FoundArticle;
import io.github.stekhub.wardroom.platform.FieldValidationException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The full-text search over the cached articles of the subscribed groups (spec 016). The query is never logged. */
@Service
@RequiredArgsConstructor
class SearchService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    /** A cursor is the number of results before the page; longer text is not looked at. */
    private static final int MAX_CURSOR_LENGTH = 9;

    private final SearchRepository searchRepository;

    /**
     * A search result.
     *
     * @param threadArticleId the ID the thread page is opened with
     * @param excerpt         {@code null} when the article has no cached text
     */
    record Result(long articleId, long groupId, String groupName, long threadArticleId, String subject,
                  String author, String authorKey, Long date, boolean unread, List<SearchExcerpt.Part> excerpt) {
    }

    /** @param nextCursor to be sent as cursor for the next page; {@code null} on the last page */
    record ResultPage(List<Result> results, String nextCursor) {
    }

    /**
     * @param query   what the owner typed; untrusted
     * @param groupId the subscribed group to search, or {@code null} for all subscribed groups
     * @param cursor  the {@code nextCursor} of the page before, or {@code null}
     * @param limit   how many results, or {@code null} for the default
     * @throws FieldValidationException when a parameter is invalid
     */
    ResultPage search(String query, Long groupId, String cursor, Integer limit) {
        if (query == null || query.isBlank()) {
            throw new FieldValidationException("q", "Enter what to search for.");
        }
        if (query.length() > SearchQuery.MAX_LENGTH) {
            throw new FieldValidationException("q",
                    "The search can have at most " + SearchQuery.MAX_LENGTH + " characters.");
        }
        SearchQuery searchQuery = SearchQuery.parse(query);
        if (searchQuery.terms().isEmpty()) {
            throw new FieldValidationException("q", "Enter what to search for.");
        }
        if (searchQuery.terms().size() > SearchQuery.MAX_TERMS) {
            throw new FieldValidationException("q",
                    "The search can have at most " + SearchQuery.MAX_TERMS + " words or phrases.");
        }
        int pageLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (pageLimit < 1 || pageLimit > MAX_LIMIT) {
            throw new FieldValidationException("limit", "The limit must be between 1 and " + MAX_LIMIT + ".");
        }
        int offset = cursor == null ? 0 : offsetOf(cursor);
        Integer searchedGroupId = groupId == null ? null : subscribedGroupId(groupId);

        String matchExpression = searchQuery.toMatchExpression();
        if (matchExpression.isEmpty()) {
            // Only punctuation: nothing in the index can match.
            return new ResultPage(List.of(), null);
        }
        // One more than the page shows whether another page follows.
        List<FoundArticle> found = searchRepository.find(matchExpression, searchedGroupId, offset, pageLimit + 1);
        boolean more = found.size() > pageLimit;
        List<Result> results = found.stream().limit(pageLimit).map(SearchService::toResult).toList();
        return new ResultPage(results, more ? Integer.toString(offset + pageLimit) : null);
    }

    private static Result toResult(FoundArticle foundArticle) {
        return new Result(foundArticle.articleId(), foundArticle.groupId(), foundArticle.groupName(),
                foundArticle.threadRootId(), foundArticle.subject(), foundArticle.from(), foundArticle.authorKey(),
                foundArticle.date(), foundArticle.unread(),
                SearchExcerpt.of(foundArticle.snippet(), foundArticle.textStart()));
    }

    private int subscribedGroupId(long groupId) {
        if (groupId >= 1 && groupId <= Integer.MAX_VALUE && searchRepository.isSubscribed((int) groupId)) {
            return (int) groupId;
        }
        throw new FieldValidationException("groupId", "This is not a subscribed group.");
    }

    private static int offsetOf(String cursor) {
        if (cursor.length() <= MAX_CURSOR_LENGTH && cursor.chars().allMatch(Character::isDigit)
                && !cursor.isEmpty()) {
            return Integer.parseInt(cursor);
        }
        throw new FieldValidationException("cursor", "This is not a cursor of this list.");
    }
}
