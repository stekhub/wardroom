package io.github.stekhub.wardroom.windows.internal;

import io.github.stekhub.wardroom.platform.FieldValidationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Opens a link of an article in the default browser of the owner (spec 026). The window of the Windows app is a
 * browser with a profile of its own, without the owner's logins and extensions, so the target is not opened there.
 *
 * <p>The address is part of the API in every mode, so the frontend has its types; outside the desktop mode it
 * answers {@code 404}.
 */
@Slf4j
@Tag(name = "Windows app")
@RestController
@RequiredArgsConstructor
class LinkController {

    private final ObjectProvider<LinkOpener> linkOpener;

    @Operation(summary = "Opens an address in the default browser; only in the Windows app",
            operationId = "openLink")
    @ApiResponse(responseCode = "204", description = "The browser was asked to open the address")
    @ApiResponse(responseCode = "400", description = "The address is not a valid http or https address",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Wardroom does not run as the Windows app",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "500", description = "No browser could be asked",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping(path = "/api/windows-app/open-link", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void open(@Valid @RequestBody OpenLinkRequest request) {
        LinkOpener opener = linkOpener.getIfAvailable();
        if (opener == null) {
            throw failure(HttpStatus.NOT_FOUND, "Wardroom does not run as the Windows app.");
        }
        URI link = OpenableLink.of(request.url()).orElseThrow(() -> new FieldValidationException("url",
                "Wardroom opens only addresses that start with http:// or https://."));
        try {
            opener.open(link);
        } catch (IOException | RuntimeException e) {
            // The address is not logged: it comes from an article.
            log.warn("The default browser could not be asked to open a link: {}", e.getClass().getSimpleName());
            throw failure(HttpStatus.INTERNAL_SERVER_ERROR, "The browser could not be opened.");
        }
    }

    private static ErrorResponseException failure(HttpStatus status, String detail) {
        return new ErrorResponseException(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    @Schema(name = "OpenLinkRequest")
    record OpenLinkRequest(
            @Schema(description = "The address to open, http or https") @NotNull String url) {
    }
}
