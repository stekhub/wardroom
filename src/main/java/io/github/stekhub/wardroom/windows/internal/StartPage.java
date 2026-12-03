package io.github.stekhub.wardroom.windows.internal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.OptionalInt;
import org.springframework.context.SmartLifecycle;
import org.springframework.web.util.HtmlUtils;

/**
 * The short start page of the Windows app (spec 026). It answers on the port of the app while the application starts,
 * so the window can open at once. Right before the web server of the application takes the port, the page's server
 * closes; the page then finds the application and goes to it.
 *
 * <p>The page asks {@value #STATUS_PATH} every half second. This server answers it with {@code 503}; any other answer
 * means that the application has taken over. After a failed start the answer says so, and after 60 seconds without the
 * application the page gives up. Both name the log folder.
 */
public final class StartPage implements SmartLifecycle {

    static final String STATUS_PATH = "/windows-app/start-status";

    /** Right before the web server of the application starts (Spring Boot's own phase is 2147481599). */
    static final int PHASE = Integer.MAX_VALUE - 4096;

    private final HttpServer server;
    private final byte[] page;
    private volatile boolean failed;
    private volatile boolean closed;

    private StartPage(HttpServer server, Path logFolder) {
        this.server = server;
        this.page = pageFor(logFolder);
        server.createContext("/", this::answer);
        server.start();
    }

    /**
     * Opens the start page on the port of the last start when it is free, so the address of the window stays the same
     * (ADR 0036), and on another free port otherwise.
     *
     * @param storedPort the port of the last start, or empty at the first start
     * @param logFolder  the folder of the log files, named when the start fails
     */
    public static StartPage openOnStoredOrFreePort(OptionalInt storedPort, Path logFolder) throws IOException {
        if (storedPort.isPresent()) {
            try {
                return open(storedPort.getAsInt(), logFolder);
            } catch (BindException e) {
                // Taken by another program; a new port is picked.
            }
        }
        return open(0, logFolder);
    }

    /**
     * Opens the start page on the loopback address.
     *
     * @param port      the port to listen on; {@code 0} for a free one
     * @param logFolder the folder of the log files, named when the start fails
     * @throws BindException when the port is taken
     */
    public static StartPage open(int port, Path logFolder) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        return new StartPage(server, logFolder);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    /** The start failed; the page says so at its next question. */
    public void reportFailure() {
        failed = true;
    }

    public boolean isClosed() {
        return closed;
    }

    /** Frees the port. */
    public void close() {
        if (!closed) {
            closed = true;
            server.stop(0);
        }
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            if (!HostCheck.isAllowed(exchange.getRequestHeaders().getFirst("Host"), port())) {
                exchange.sendResponseHeaders(HostCheckFilter.MISDIRECTED_REQUEST, -1);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if (path.equals(STATUS_PATH)) {
                byte[] status = RunningInstance.statusBody(failed ? "FAILED" : "STARTING")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(503, status.length);
                write(exchange, status);
            } else if (path.equals("/")) {
                exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                exchange.getResponseHeaders().set("Content-Security-Policy",
                        "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'");
                exchange.sendResponseHeaders(200, page.length);
                write(exchange, page);
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
        }
    }

    private static void write(HttpExchange exchange, byte[] body) throws IOException {
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private static byte[] pageFor(Path logFolder) {
        try (InputStream template = StartPage.class.getResourceAsStream("start-page.html")) {
            if (template == null) {
                throw new IllegalStateException("The start page is missing from the application");
            }
            String html = new String(template.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("{{LOG_FOLDER}}", HtmlUtils.htmlEscape(logFolder.toString()))
                    .replace("{{STATUS_PATH}}", STATUS_PATH);
            return html.getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Closes the page right before the web server of the application takes the port. */
    @Override
    public void start() {
        close();
    }

    @Override
    public void stop() {
        close();
    }

    @Override
    public boolean isRunning() {
        return closed;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
