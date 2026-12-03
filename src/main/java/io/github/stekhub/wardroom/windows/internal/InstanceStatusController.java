package io.github.stekhub.wardroom.windows.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Says that the application has started and that it is Wardroom (spec 026). The start page asks here to learn that
 * the application has taken over its port, and a second start asks here before it opens a window. It needs no login
 * and reveals nothing else.
 */
@RestController
@ConditionalOnBooleanProperty("wardroom.windows-app")
class InstanceStatusController {

    @GetMapping(path = StartPage.STATUS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    String status() {
        return RunningInstance.statusBody("RUNNING");
    }
}
