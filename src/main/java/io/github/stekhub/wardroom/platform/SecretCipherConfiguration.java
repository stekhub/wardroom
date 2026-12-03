package io.github.stekhub.wardroom.platform;

import io.github.stekhub.wardroom.platform.SecretKeyLoader.LoadedKey;
import java.nio.file.Path;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Loads the key when the application starts (spec 002, ADR 0025): from a key file, or in the Windows app protected by
 * Windows (ADR 0037).
 */
@Configuration(proxyBeanMethods = false)
class SecretCipherConfiguration {

    @Bean
    SecretCipher secretCipher(WardroomProperties properties, KeyProtector keyProtector) {
        Path externalKeyFile = properties.externalEncryptionKeyFile().orElse(null);
        LoadedKey loadedKey = properties.windowsApp()
                ? SecretKeyLoader.loadProtected(properties.dataDir(), externalKeyFile, keyProtector)
                : SecretKeyLoader.load(properties.dataDir(), externalKeyFile);
        return new SecretCipher(loadedKey.key(), loadedKey.generated());
    }

    /** Called only in the Windows app. Tests put a protector of their own in its place. */
    @Bean
    KeyProtector keyProtector() {
        return new DpapiKeyProtector();
    }
}
