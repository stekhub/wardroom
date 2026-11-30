package io.github.stekhub.wardroom.updates.internal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The endpoints of the update hint (spec 025). */
@Tag(name = "Updates")
@RestController
@RequiredArgsConstructor
class UpdateController {

    /** The link is built here, so that the answer of GitHub cannot lead the owner elsewhere. */
    private static final String RELEASE_NOTES_URL = "https://github.com/stekhub/wardroom/releases/tag/v";

    private final UpdateCheckService updateCheckService;

    @Operation(summary = "Returns the newer version of Wardroom that is available, if any",
            operationId = "getUpdate")
    @ApiResponse(responseCode = "200", description = "The newer version, or null values")
    @GetMapping(path = "/api/update", produces = MediaType.APPLICATION_JSON_VALUE)
    UpdateBody update() {
        Optional<ReleaseVersion> availableVersion = updateCheckService.availableVersion();
        return new UpdateBody(availableVersion.map(ReleaseVersion::toString).orElse(null),
                availableVersion.map(version -> RELEASE_NOTES_URL + version).orElse(null));
    }

    @Operation(summary = "Hides the hint until a still newer version is released", operationId = "dismissUpdate")
    @ApiResponse(responseCode = "204", description = "The hint is hidden")
    @ApiResponse(responseCode = "400", description = "The text is not a version", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping(path = "/api/update/dismiss", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(@Valid @RequestBody DismissRequest request) {
        updateCheckService.dismiss(request.version());
    }

    @Schema(name = "Update")
    record UpdateBody(
            @Schema(description = "The newer version, for example 1.1.0; null when no newer version is known, it was"
                    + " dismissed, or the check is switched off") String availableVersion,
            @Schema(description = "The address of the release notes of that version; null with it")
            String releaseNotesUrl) {
    }

    @Schema(name = "UpdateDismissal")
    record DismissRequest(
            @Schema(description = "The version to hide the hint for, for example 1.1.0") @NotNull String version) {
    }
}
