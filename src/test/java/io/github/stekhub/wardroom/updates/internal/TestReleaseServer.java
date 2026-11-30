package io.github.stekhub.wardroom.updates.internal;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A local HTTP server that stands in for the address of the latest release. It answers what a test tells it to. */
final class TestReleaseServer implements AutoCloseable {

    private final HttpServer httpServer;
    private final List<Headers> requestHeaders = new CopyOnWriteArrayList<>();
    private volatile int status = 404;
    private volatile String body = "";
    private volatile Duration delay = Duration.ZERO;

    TestReleaseServer() {
        try {
            httpServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        httpServer.createContext("/", exchange -> {
            requestHeaders.add(exchange.getRequestHeaders());
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] answerBytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, answerBytes.length == 0 ? -1 : answerBytes.length);
            if (answerBytes.length > 0) {
                exchange.getResponseBody().write(answerBytes);
            }
            exchange.close();
        });
        httpServer.start();
    }

    URI address() {
        return URI.create("http://localhost:" + httpServer.getAddress().getPort() + "/releases/latest");
    }

    /** From now on, the server answers with this status and body, without a delay. */
    void answers(int newStatus, String newBody) {
        status = newStatus;
        body = newBody;
        delay = Duration.ZERO;
    }

    /** From now on, the server answers with the release of this tag. */
    void answersWithRelease(String tagName) {
        answers(200, "{\"tag_name\": \"" + tagName + "\", \"prerelease\": false, \"draft\": false,"
                + " \"html_url\": \"https://example.invalid/elsewhere\"}");
    }

    void answersAfter(Duration newDelay) {
        delay = newDelay;
    }

    /** @return the headers of every request so far */
    List<Headers> requestHeaders() {
        return requestHeaders;
    }

    @Override
    public void close() {
        httpServer.stop(0);
    }
}
