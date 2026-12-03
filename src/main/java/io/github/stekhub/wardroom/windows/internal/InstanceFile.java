package io.github.stekhub.wardroom.windows.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Properties;

/**
 * The file {@code desktop.port} in the data folder (spec 026): the port of the Windows app, which is used again at
 * the next start (ADR 0036), the process that runs it, and whether the message about the notification area was shown.
 *
 * <p>A file that cannot be read counts as empty, so a damaged file never stops the start.
 */
public final class InstanceFile {

    public static final String FILE_NAME = "desktop.port";

    private static final String PORT = "port";
    private static final String PROCESS_ID = "processId";
    private static final String CLOSE_MESSAGE_SHOWN = "closeMessageShown";

    private final Path file;

    public InstanceFile(Path dataFolder) {
        this.file = dataFolder.resolve(FILE_NAME);
    }

    /** @return the port of the last start */
    public OptionalInt port() {
        return number(PORT).filter(port -> port > 0 && port <= 65535)
                .map(port -> OptionalInt.of(port.intValue())).orElseGet(OptionalInt::empty);
    }

    /** @return the process that wrote the file, unless it ended in an orderly way */
    public OptionalLong processId() {
        return number(PROCESS_ID).map(OptionalLong::of).orElseGet(OptionalLong::empty);
    }

    public boolean closeMessageShown() {
        return Boolean.parseBoolean(read().getProperty(CLOSE_MESSAGE_SHOWN));
    }

    /** Called when the Windows app has its port. */
    public synchronized void storeRunning(int port, long processId) {
        Properties properties = read();
        properties.setProperty(PORT, Integer.toString(port));
        properties.setProperty(PROCESS_ID, Long.toString(processId));
        write(properties);
    }

    /** Called when the Windows app ends; the port stays for the next start. */
    public synchronized void clearProcess() {
        Properties properties = read();
        properties.remove(PROCESS_ID);
        write(properties);
    }

    public synchronized void markCloseMessageShown() {
        Properties properties = read();
        properties.setProperty(CLOSE_MESSAGE_SHOWN, "true");
        write(properties);
    }

    private Optional<Long> number(String key) {
        String value = read().getProperty(key);
        try {
            return value == null ? Optional.empty() : Optional.of(Long.parseLong(value.strip()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private Properties read() {
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                properties.load(input);
            } catch (IOException | IllegalArgumentException e) {
                return new Properties();
            }
        }
        return properties;
    }

    private void write(Properties properties) {
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream output = Files.newOutputStream(file)) {
                properties.store(output, "Wardroom for Windows");
            }
        } catch (IOException e) {
            throw new UncheckedIOException("The file " + file + " cannot be written", e);
        }
    }
}
