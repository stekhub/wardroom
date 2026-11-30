package io.github.stekhub.wardroom.updates.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Switches on the scheduling that the update check needs (spec 025). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(UpdateCheckProperties.class)
class UpdateCheckConfiguration {
}
