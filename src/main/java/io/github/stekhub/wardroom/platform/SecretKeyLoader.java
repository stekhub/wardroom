package io.github.stekhub.wardroom.platform;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import lombok.extern.slf4j.Slf4j;

/**
 * Finds the key for stored secrets when the application starts (spec 002, spec 012, ADR 0025).
 *
 * <ul>
 * <li>Normally the key is the file {@code credentials.key} in the data directory. It is created when missing.</li>
 * <li>When the owner names a key file outside the data directory, only that file is used. It is never created.</li>
 * <li>A key file that exists but cannot be used stops the start. It is never overwritten, because it may be
 * recoverable.</li>
 * </ul>
 *
 * <p>The Windows app keeps the key protected by Windows instead, in {@code credentials.dpapi} (ADR 0037); see
 * {@link #loadProtected}.
 */
@Slf4j
final class SecretKeyLoader {

    static final String KEY_FILE_NAME = "credentials.key";
    static final String PROTECTED_KEY_FILE_NAME = "credentials.dpapi";
    static final String UNREADABLE_SUFFIX = ".unreadable";
    static final String REPLACED_SUFFIX = ".replaced";
    static final int KEY_LENGTH_BYTES = 32;

    private static final String KEY_ALGORITHM = "AES";
    private static final String OWNER_ONLY = "rw-------";

    private SecretKeyLoader() {
    }

    /**
     * @param key       the key
     * @param generated whether the key was created by this start; secrets stored earlier cannot be read with it
     */
    record LoadedKey(SecretKey key, boolean generated) {
    }

    /**
     * @param dataDirectory   the data directory of the instance
     * @param externalKeyFile the key file outside the data directory, or {@code null} when none is configured
     * @throws SecretKeyException when a key file exists but cannot be used, or the external one is missing
     */
    static LoadedKey load(Path dataDirectory, Path externalKeyFile) {
        Path internalKeyFile = dataDirectory.resolve(KEY_FILE_NAME);
        if (externalKeyFile != null) {
            if (!Files.exists(externalKeyFile)) {
                throw new SecretKeyException("The key file " + externalKeyFile + " named by "
                        + "WARDROOM_ENCRYPTION_KEY_FILE does not exist. Wardroom does not create a key there.");
            }
            SecretKey key = read(externalKeyFile);
            if (Files.exists(internalKeyFile, LinkOption.NOFOLLOW_LINKS)) {
                log.warn("The key file {} is no longer used, because WARDROOM_ENCRYPTION_KEY_FILE is set. It can be "
                        + "deleted once the setup works.", internalKeyFile);
            }
            return new LoadedKey(key, false);
        }
        if (Files.exists(internalKeyFile, LinkOption.NOFOLLOW_LINKS)) {
            return new LoadedKey(read(internalKeyFile), false);
        }
        return new LoadedKey(generate(internalKeyFile), true);
    }

    /**
     * Loads the key of the Windows app, which Windows protects (ADR 0037).
     *
     * <ul>
     * <li>{@code WARDROOM_ENCRYPTION_KEY_FILE} is not used; when it is set, the start stops, so the owner does not
     * believe the key is elsewhere.</li>
     * <li>An unprotected {@code credentials.key}, for example in a data folder copied in by hand, belongs to the
     * database next to it. It is protected, read back, and then deleted. A protected key that was there before is kept
     * as {@code credentials.dpapi.replaced}.</li>
     * <li>A protected key that Windows cannot decrypt, for example after the data folder was moved to another computer
     * or user, is kept as {@code credentials.dpapi.unreadable}, and a new key is created, as for a lost key file.</li>
     * <li>Without a key, a new one is created and protected.</li>
     * </ul>
     *
     * @param dataDirectory   the data directory of the instance
     * @param externalKeyFile the key file named by {@code WARDROOM_ENCRYPTION_KEY_FILE}, or {@code null}
     * @param keyProtector    the protection of Windows
     * @throws SecretKeyException when the variable is set, or a key cannot be used and is not left behind by a move
     */
    static LoadedKey loadProtected(Path dataDirectory, Path externalKeyFile, KeyProtector keyProtector) {
        if (externalKeyFile != null) {
            throw new SecretKeyException("WARDROOM_ENCRYPTION_KEY_FILE is set, but the Windows app does not use it: "
                    + "Windows protects the key in the data folder. Remove the variable to start Wardroom.");
        }
        Path unprotectedKeyFile = dataDirectory.resolve(KEY_FILE_NAME);
        Path protectedKeyFile = dataDirectory.resolve(PROTECTED_KEY_FILE_NAME);
        if (Files.exists(unprotectedKeyFile, LinkOption.NOFOLLOW_LINKS)) {
            return new LoadedKey(protectUnprotectedKey(unprotectedKeyFile, protectedKeyFile, keyProtector), false);
        }
        if (Files.exists(protectedKeyFile, LinkOption.NOFOLLOW_LINKS)) {
            byte[] protectedKey = readBytes(protectedKeyFile);
            byte[] keyBytes;
            try {
                keyBytes = keyProtector.unprotect(protectedKey);
            } catch (SecretKeyException e) {
                Path unreadableFile = protectedKeyFile.resolveSibling(PROTECTED_KEY_FILE_NAME + UNREADABLE_SUFFIX);
                move(protectedKeyFile, unreadableFile);
                log.warn("The key in {} cannot be decrypted by this Windows user on this computer, for example "
                        + "because the data folder was moved. It was kept as {}, and a new key is created. The NNTP "
                        + "password has to be entered again.", protectedKeyFile, unreadableFile.getFileName());
                return new LoadedKey(generateProtected(protectedKeyFile, keyProtector), true);
            }
            return new LoadedKey(keyOf(keyBytes, protectedKeyFile), false);
        }
        return new LoadedKey(generateProtected(protectedKeyFile, keyProtector), true);
    }

    private static SecretKey protectUnprotectedKey(Path unprotectedKeyFile, Path protectedKeyFile,
            KeyProtector keyProtector) {
        SecretKey key = read(unprotectedKeyFile);
        byte[] protectedKey = keyProtector.protect(key.getEncoded());
        if (!MessageDigest.isEqual(keyProtector.unprotect(protectedKey), key.getEncoded())) {
            throw new SecretKeyException("Windows did not give back the key of " + unprotectedKeyFile + " after "
                    + "protecting it. The file was not changed.");
        }
        if (Files.exists(protectedKeyFile, LinkOption.NOFOLLOW_LINKS)) {
            Path replacedFile = protectedKeyFile.resolveSibling(PROTECTED_KEY_FILE_NAME + REPLACED_SUFFIX);
            move(protectedKeyFile, replacedFile);
            log.warn("{} replaces the protected key that was there before; that key was kept as {}.",
                    unprotectedKeyFile.getFileName(), replacedFile.getFileName());
        }
        writeNew(protectedKeyFile, protectedKey);
        try {
            Files.delete(unprotectedKeyFile);
        } catch (IOException e) {
            throw new SecretKeyException("The key of " + unprotectedKeyFile + " is now protected by Windows in "
                    + protectedKeyFile + ", but the unprotected file cannot be deleted: " + e + ". Delete it by hand.",
                    e);
        }
        log.info("The key in {} is now protected by Windows in {}; the unprotected file was deleted.",
                unprotectedKeyFile, protectedKeyFile.getFileName());
        return key;
    }

    private static SecretKey generateProtected(Path protectedKeyFile, KeyProtector keyProtector) {
        byte[] keyBytes = new byte[KEY_LENGTH_BYTES];
        new SecureRandom().nextBytes(keyBytes);
        writeNew(protectedKeyFile, keyProtector.protect(keyBytes));
        log.info("Created the key for stored secrets, protected by Windows, in {}", protectedKeyFile);
        return new SecretKeySpec(keyBytes, KEY_ALGORITHM);
    }

    private static void writeNew(Path file, byte[] content) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new SecretKeyException("The key file " + file + " cannot be written: " + e, e);
        }
    }

    private static void move(Path source, Path target) {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new SecretKeyException("The key file " + source + " cannot be renamed to " + target + ": " + e
                    + ". The file was not changed.", e);
        }
    }

    private static byte[] readBytes(Path keyFile) {
        try {
            return Files.readAllBytes(keyFile);
        } catch (IOException e) {
            throw new SecretKeyException("The key file " + keyFile + " cannot be read: " + e + ". The file was "
                    + "not changed.", e);
        }
    }

    private static SecretKey keyOf(byte[] keyBytes, Path keyFile) {
        if (keyBytes.length != KEY_LENGTH_BYTES) {
            throw new SecretKeyException("The key file " + keyFile + " has " + keyBytes.length + " bytes; a key "
                    + "has exactly " + KEY_LENGTH_BYTES + ". The file was not changed.");
        }
        return new SecretKeySpec(keyBytes, KEY_ALGORITHM);
    }

    private static SecretKey read(Path keyFile) {
        return keyOf(readBytes(keyFile), keyFile);
    }

    private static SecretKey generate(Path keyFile) {
        byte[] keyBytes = new byte[KEY_LENGTH_BYTES];
        new SecureRandom().nextBytes(keyBytes);
        try {
            Files.createDirectories(keyFile.getParent());
            // The file is created with its final permissions, so the key is never readable by others.
            if (keyFile.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createFile(keyFile,
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY)));
            } else {
                Files.createFile(keyFile);
            }
            Files.write(keyFile, keyBytes, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException e) {
            throw new SecretKeyException("The key file " + keyFile + " appeared while Wardroom was starting. "
                    + "The file was not changed.", e);
        } catch (IOException e) {
            throw new SecretKeyException("The key file " + keyFile + " cannot be created: " + e, e);
        }
        log.info("Created the key for stored secrets in {}", keyFile);
        return new SecretKeySpec(keyBytes, KEY_ALGORITHM);
    }
}
