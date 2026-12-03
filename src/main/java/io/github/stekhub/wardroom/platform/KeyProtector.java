package io.github.stekhub.wardroom.platform;

/**
 * Protects the key for stored secrets with the operating system, so that a copy of the data directory does not
 * reveal it (ADR 0037). The Windows app uses DPAPI; tests put a protector of their own in its place.
 */
public interface KeyProtector {

    /** @return the key, encrypted so that only the current user on this computer can decrypt it */
    byte[] protect(byte[] key);

    /**
     * @return the key
     * @throws SecretKeyException when the data cannot be decrypted, for example on another computer or by another user
     */
    byte[] unprotect(byte[] protectedKey);
}
