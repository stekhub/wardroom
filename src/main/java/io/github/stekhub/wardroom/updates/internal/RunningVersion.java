package io.github.stekhub.wardroom.updates.internal;

import java.util.Optional;

/** The version of the Wardroom that is running. */
interface RunningVersion {

    /**
     * @return the version, or nothing in a development build: one without version information, or with a version
     *         that is not a release version
     */
    Optional<ReleaseVersion> current();
}
