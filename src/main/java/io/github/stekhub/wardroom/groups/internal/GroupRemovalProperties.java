package io.github.stekhub.wardroom.groups.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param background whether the articles of unsubscribed groups are removed in a thread of their own (ADR 0043).
 *                   The tests switch this off: the removal then runs in the thread that asked for it, so a test
 *                   sees its result.
 */
@ConfigurationProperties("wardroom.group-removal")
record GroupRemovalProperties(@DefaultValue("true") boolean background) {
}
