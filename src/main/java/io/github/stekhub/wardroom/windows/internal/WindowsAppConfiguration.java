package io.github.stekhub.wardroom.windows.internal;

import java.awt.Desktop;
import java.io.IOException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * The parts of the desktop mode inside the application (ADR 0036), active only with {@code wardroom.windows-app=true}.
 * The window, the icon and the start page are set up by {@link io.github.stekhub.wardroom.windows.WindowsApp} around
 * the application.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("wardroom.windows-app")
class WindowsAppConfiguration {

    /**
     * Stops the start on another system than Windows, before any other part of the application is created, so the
     * switch does not half work there. The name of the system is the property {@code os.name}.
     */
    @Bean
    static BeanFactoryPostProcessor windowsOnly(Environment environment) {
        String operatingSystem = environment.getProperty("os.name");
        if (!isWindows(operatingSystem)) {
            throw new IllegalStateException("wardroom.windows-app=true is set, but this system is " + operatingSystem
                    + ". The Windows app runs on Windows only; start Wardroom without the switch, as the image does.");
        }
        return beanFactory -> {
        };
    }

    /** Before Spring Security, so a refused request never reaches the login or the setup. */
    @Bean
    FilterRegistrationBean<HostCheckFilter> hostCheckFilter() {
        FilterRegistrationBean<HostCheckFilter> registration = new FilterRegistrationBean<>(new HostCheckFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /** A link of an article opens in the default browser of the owner, not in the window's own browser. */
    @Bean
    LinkOpener linkOpener() {
        return link -> {
            try {
                Desktop.getDesktop().browse(link);
            } catch (UnsupportedOperationException e) {
                throw new IOException("This system cannot open a browser", e);
            }
        };
    }

    static boolean isWindows(String operatingSystem) {
        return operatingSystem != null && operatingSystem.startsWith("Windows");
    }
}
