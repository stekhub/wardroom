package io.github.stekhub.wardroom.platform;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Stands in for the protection of Windows in tests, which also run on other systems (ADR 0037). What it protects is
 * marked and turned around, so a test can tell it from the key; it is no protection.
 */
public final class TestKeyProtector implements KeyProtector {

    private static final byte[] MARK = "protected-for-this-user:".getBytes(StandardCharsets.UTF_8);

    @Override
    public byte[] protect(byte[] key) {
        byte[] protectedKey = Arrays.copyOf(MARK, MARK.length + key.length);
        for (int index = 0; index < key.length; index++) {
            protectedKey[MARK.length + index] = key[key.length - 1 - index];
        }
        return protectedKey;
    }

    @Override
    public byte[] unprotect(byte[] protectedKey) {
        if (protectedKey.length < MARK.length
                || !Arrays.equals(MARK, Arrays.copyOf(protectedKey, MARK.length))) {
            throw new SecretKeyException("Not protected for this user");
        }
        byte[] key = new byte[protectedKey.length - MARK.length];
        for (int index = 0; index < key.length; index++) {
            key[index] = protectedKey[protectedKey.length - 1 - index];
        }
        return key;
    }
}
