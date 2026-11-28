package io.github.stekhub.wardroom.articles.internal;

import io.github.stekhub.wardroom.articles.internal.SearchService.Result;
import io.github.stekhub.wardroom.articles.internal.SearchService.ResultPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The endpoint of the full-text search (spec 016). */
@Tag(name = "Search")
@RestController
@RequiredArgsConstructor
class SearchController {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final SearchService searchService;

    @Schema(name = "SearchExcerptPart", description = "A piece of the excerpt of a search result; untrusted text")
    record ExcerptPartBody(
            @NotNull String text,
            @Schema(description = "Whether the piece is a word that was searched for")
            @NotNull boolean match) {
    }

    @Schema(name = "SearchResult", description = "An article that the search found. All text in it is untrusted")
    record SearchResultBody(
            @NotNull long articleId,
            @Schema(description = "The group that was searched; in a search of all groups, the first subscribed "
                    + "group by name where the article is located")
            @NotNull long groupId,
            @NotNull String groupName,
            @Schema(description = "The ID the thread page is opened with, as the rootId of a thread card")
            @NotNull long threadArticleId,
            @Schema(nullable = true) String subject,
            @Schema(nullable = true) String author,
            @Schema(description = "The key the author icon is derived from", nullable = true)
            String authorKey,
            @Schema(description = "UTC milliseconds; null when the date cannot be read", nullable = true)
            Long date,
            @NotNull boolean unread,
            @Schema(description = "The text around the words found, or the start of the text when only the "
                    + "subject or the author matched; null when the article has no cached text", nullable = true)
            List<ExcerptPartBody> excerpt) {

        static SearchResultBody of(Result result) {
            return new SearchResultBody(result.articleId(), result.groupId(), result.groupName(),
                    result.threadArticleId(), result.subject(), result.author(), result.authorKey(), result.date(),
                    result.unread(), result.excerpt() == null ? null : result.excerpt().stream()
                            .map(part -> new ExcerptPartBody(part.text(), part.match())).toList());
        }
    }

    @Schema(name = "SearchResultPage", description = "One page of search results, the best match first")
    record SearchResultPageBody(
            @NotNull List<SearchResultBody> results,
            @Schema(description = "To be sent as cursor for the next page; null on the last page", nullable = true)
            String nextCursor) {
    }

    @Operation(summary = "Searches the cached articles of the subscribed groups, or of one of them, by words in "
            + "the subject, the author and the text", operationId = "searchArticles")
    @ApiResponse(responseCode = "200", description = "A page of results")
    @ApiResponse(responseCode = "400", description = "The query is empty or too long, the group is not "
            + "subscribed, or a parameter is invalid",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping(path = "/api/search", produces = MediaType.APPLICATION_JSON_VALUE)
    SearchResultPageBody search(
            @Parameter(description = "Words, and phrases in quotes; all must match. At most 200 characters and "
                    + "10 words or phrases")
            @RequestParam(required = false) String q,
            @Parameter(description = "Searches only this subscribed group; all subscribed groups without it")
            @RequestParam(required = false) Long groupId,
            @Parameter(description = "The nextCursor of the page before")
            @RequestParam(required = false) String cursor,
            @Parameter(description = "How many results; 50 by default, 100 at most")
            @RequestParam(required = false) Integer limit) {
        ResultPage resultPage = searchService.search(q, groupId, cursor, limit);
        return new SearchResultPageBody(resultPage.results().stream().map(SearchResultBody::of).toList(),
                resultPage.nextCursor());
    }
}
