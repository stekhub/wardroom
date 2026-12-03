package io.github.stekhub.wardroom.windows.internal;

import java.util.Map;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives the application the properties of the desktop mode (ADR 0036), such as the port and the data folder, before
 * anything reads them. They come first, so nothing else can change them.
 */
public final class WindowsAppProperties implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    private final Map<String, Object> properties;

    public WindowsAppProperties(Map<String, Object> properties) {
        this.properties = Map.copyOf(properties);
    }

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        event.getEnvironment().getPropertySources().addFirst(new MapPropertySource("windowsApp", properties));
    }

    /** Before the logging is set up, which reads the folder of the log files (Spring Boot: highest precedence + 20). */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 11;
    }
}
