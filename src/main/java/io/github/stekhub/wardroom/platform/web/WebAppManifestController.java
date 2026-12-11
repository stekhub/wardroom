package io.github.stekhub.wardroom.platform.web;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the manifest of the installable web app (spec 017). It is a file of the frontend like the others, but
 * the web server does not know its media type and would send it as unnamed data.
 */
@RestController
class WebAppManifestController {

    static final MediaType MANIFEST_MEDIA_TYPE = MediaType.parseMediaType("application/manifest+json");

    private final Resource manifest = new ClassPathResource("static/manifest.webmanifest");

    /** @return the manifest, checked with the server on every load like the page itself */
    @GetMapping("/manifest.webmanifest")
    ResponseEntity<Resource> manifest() {
        if (!manifest.isReadable()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MANIFEST_MEDIA_TYPE)
                .cacheControl(CacheControl.noCache())
                .body(manifest);
    }
}
