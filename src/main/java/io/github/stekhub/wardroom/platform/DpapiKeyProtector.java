package io.github.stekhub.wardroom.platform;

import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinCrypt;
import java.nio.charset.StandardCharsets;

/**
 * The Data Protection API of Windows, for the current user (ADR 0037). Only the same Windows user on the same computer
 * can decrypt what it encrypts, without a password prompt. Used only by the Windows app.
 */
final class DpapiKeyProtector implements KeyProtector {

    /** A fixed purpose text as additional entropy, so that other programs of the user cannot decrypt it by accident. */
    private static final byte[] ENTROPY = "Wardroom: the key for stored secrets".getBytes(StandardCharsets.UTF_8);

    private static final String DESCRIPTION = "Wardroom";

    @Override
    public byte[] protect(byte[] key) {
        try {
            return Crypt32Util.cryptProtectData(key, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, DESCRIPTION, null);
        } catch (Win32Exception e) {
            throw new SecretKeyException("Windows could not protect the key for stored secrets: " + e.getMessage(), e);
        }
    }

    @Override
    public byte[] unprotect(byte[] protectedKey) {
        try {
            return Crypt32Util.cryptUnprotectData(protectedKey, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null);
        } catch (Win32Exception e) {
            throw new SecretKeyException("Windows could not decrypt the key for stored secrets: " + e.getMessage(), e);
        }
    }
}
