package io.github.stekhub.wardroom.windows.internal;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;

/**
 * Finds a Windows app that already runs on the same data folder (spec 026): the process of {@code desktop.port} is
 * alive, and its port answers as Wardroom. A file left behind by a crash fails one of the two and is ignored.
 */
public final class RunningInstance {

    /** What the start page and the application answer at {@link StartPage#STATUS_PATH}. */
    static final String MARK = "\"application\":\"Wardroom\"";

    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private RunningInstance() {
    }

    /** @return the address of the running Windows app */
    public static Optional<URI> find(InstanceFile instanceFile) {
        return find(instanceFile, RunningInstance::isAlive, RunningInstance::answersAsWardroom);
    }

    static Optional<URI> find(InstanceFile instanceFile, LongPredicate processIsAlive,
            IntPredicate portAnswersAsWardroom) {
        OptionalInt port = instanceFile.port();
        OptionalLong processId = instanceFile.processId();
        if (port.isEmpty() || processId.isEmpty() || !processIsAlive.test(processId.getAsLong())
                || !portAnswersAsWardroom.test(port.getAsInt())) {
            return Optional.empty();
        }
        return Optional.of(address(port.getAsInt()));
    }

    public static URI address(int port) {
        return URI.create("http://127.0.0.1:" + port + "/");
    }

    static String statusBody(String status) {
        return "{" + MARK + ",\"status\":\"" + status + "\"}";
    }

    private static boolean isAlive(long processId) {
        return ProcessHandle.of(processId).map(ProcessHandle::isAlive).orElse(false);
    }

    static boolean answersAsWardroom(int port) {
        HttpRequest request = HttpRequest.newBuilder(address(port).resolve(StartPage.STATUS_PATH))
                .timeout(TIMEOUT).GET().build();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString()).body().contains(MARK);
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
