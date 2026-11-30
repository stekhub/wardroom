package io.github.stekhub.wardroom.updates.internal;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

/** Reads the running version from the build information, which the section "About" shows as well. */
@Component
@RequiredArgsConstructor
class BuildRunningVersion implements RunningVersion {

    private final ObjectProvider<BuildProperties> buildProperties;

    @Override
    public Optional<ReleaseVersion> current() {
        BuildProperties build = buildProperties.getIfAvailable();
        return build == null ? Optional.empty() : ReleaseVersion.parse(build.getVersion());
    }
}
