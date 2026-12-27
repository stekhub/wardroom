package io.github.stekhub.wardroom.articles.internal;

import io.github.stekhub.wardroom.articles.internal.NewestService.Entry;
import io.github.stekhub.wardroom.articles.internal.NewestService.EntryPage;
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

/** The endpoint of the newest articles of all subscribed groups (spec 021). */
@Tag(name = "Newest articles")
@RestController
@RequiredArgsConstructor
class NewestController {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final NewestService newestService;

    @Schema(name = "NewestArticle", description = "An article of the list of the newest articles. All text in it "
            + "is untrusted")
    record NewestArticleBody(
            @NotNull long articleId,
            @Schema(description = "The first subscribed group by name where the article is located")
            @NotNull long groupId,
            @NotNull String groupName,
            @Schema(description = "The ID the thread page is opened with, as the rootId of a thread card")
            @NotNull long threadArticleId,
            @Schema(nullable = true) String subject,
            @Schema(nullable = true) String author,
            @Schema(description = "The key the author icon is derived from", nullable = true)
            String authorKey,
            @Schema(description = "UTC milliseconds")
            @NotNull long date,
            @NotNull boolean unread,
            @Schema(description = "The beginning of the text, as on a thread card; null when the article has no "
                    + "cached text", nullable = true)
            String excerpt) {

        static NewestArticleBody of(Entry entry) {
            return new NewestArticleBody(entry.articleId(), entry.groupId(), entry.groupName(),
                    entry.threadArticleId(), entry.subject(), entry.author(), entry.authorKey(), entry.date(),
                    entry.unread(), entry.excerpt());
        }
    }

    @Schema(name = "NewestArticlePage", description = "One page of the newest articles, the newest first")
    record NewestArticlePageBody(
            @NotNull List<NewestArticleBody> items,
            @Schema(description = "To be sent as cursor for the next page; null on the last page", nullable = true)
            String nextCursor) {
    }

    @Operation(summary = "Lists the articles of all subscribed groups by their date, the newest first",
            operationId = "listNewestArticles")
    @ApiResponse(responseCode = "200", description = "A page of articles")
    @ApiResponse(responseCode = "400", description = "A parameter is invalid",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping(path = "/api/newest", produces = MediaType.APPLICATION_JSON_VALUE)
    NewestArticlePageBody newest(
            @Parameter(description = "The nextCursor of the page before")
            @RequestParam(required = false) String cursor,
            @Parameter(description = "How many articles; 50 by default, 100 at most")
            @RequestParam(required = false) Integer limit) {
        EntryPage entryPage = newestService.newest(cursor, limit);
        return new NewestArticlePageBody(entryPage.entries().stream().map(NewestArticleBody::of).toList(),
                entryPage.nextCursor());
    }
}
