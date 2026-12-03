package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The port of the Windows app, the start page and finding a running application (spec 026, ADR 0036). */
class InstanceTest {

    @TempDir
    Path dataFolder;

    InstanceFile instanceFile;

    @BeforeEach
    void setUp() {
        instanceFile = new InstanceFile(dataFolder);
    }

    @Test
    void theFirstStartPicksAFreePortAndTheNextStartUsesItAgain() throws IOException {
        assertThat(instanceFile.port()).isEmpty();
        int firstPort;
        StartPage first = StartPage.openOnStoredOrFreePort(instanceFile.port(), dataFolder);
        try {
            firstPort = first.port();
            instanceFile.storeRunning(firstPort, 4711);
        } finally {
            first.close();
        }

        StartPage second = StartPage.openOnStoredOrFreePort(new InstanceFile(dataFolder).port(), dataFolder);
        try {
            assertThat(second.port()).isEqualTo(firstPort);
        } finally {
            second.close();
        }
    }

    @Test
    void aStoredPortThatIsTakenIsReplacedByAnotherOne() throws IOException {
        try (ServerSocket otherProgram = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            StartPage startPage = StartPage.openOnStoredOrFreePort(OptionalInt.of(otherProgram.getLocalPort()),
                    dataFolder);
            try {
                assertThat(startPage.port()).isNotEqualTo(otherProgram.getLocalPort()).isPositive();
            } finally {
                startPage.close();
            }
        }
    }

    @Test
    void theFileKeepsThePortWhenTheProcessEndsAndRemembersTheMessage() {
        instanceFile.storeRunning(49231, 4711);
        instanceFile.markCloseMessageShown();

        instanceFile.clearProcess();

        InstanceFile read = new InstanceFile(dataFolder);
        assertThat(read.port()).hasValue(49231);
        assertThat(read.processId()).isEmpty();
        assertThat(read.closeMessageShown()).isTrue();
    }

    @Test
    void aDamagedFileCountsAsEmpty() throws IOException {
        Files.writeString(dataFolder.resolve(InstanceFile.FILE_NAME), "port=not a number\nprocessId=\\u00zz");

        assertThat(instanceFile.port()).isEmpty();
        assertThat(instanceFile.processId()).isEmpty();
        assertThat(instanceFile.closeMessageShown()).isFalse();
        assertThat(RunningInstance.find(instanceFile)).isEmpty();
    }

    @Test
    void aPortOutsideTheRangeIsIgnored() throws IOException {
        Files.writeString(dataFolder.resolve(InstanceFile.FILE_NAME), "port=70000\nprocessId=1");

        assertThat(instanceFile.port()).isEmpty();
    }

    @Test
    void aRunningApplicationIsFoundByItsProcessAndItsAnswer() {
        instanceFile.storeRunning(49231, 4711);

        assertThat(RunningInstance.find(instanceFile, processId -> processId == 4711, port -> port == 49231))
                .contains(URI.create("http://127.0.0.1:49231/"));
    }

    @Test
    void aFileLeftBehindByACrashIsIgnored() {
        instanceFile.storeRunning(49231, 4711);

        assertThat(RunningInstance.find(instanceFile, processId -> false, port -> true))
                .as("the process is gone").isEmpty();
        assertThat(RunningInstance.find(instanceFile, processId -> true, port -> false))
                .as("the process ID belongs to another program now, and the port does not answer as Wardroom")
                .isEmpty();
    }

    @Test
    void withoutAFileNothingRuns() {
        assertThat(RunningInstance.find(instanceFile, processId -> true, port -> true)).isEmpty();
    }

    @Test
    void theStartPageAnswersAsWardroomAndAFreePortDoesNot() throws IOException {
        int port;
        StartPage startPage = StartPage.open(0, dataFolder);
        try {
            port = startPage.port();
            instanceFile.storeRunning(port, ProcessHandle.current().pid());

            assertThat(RunningInstance.answersAsWardroom(port)).isTrue();
            assertThat(RunningInstance.find(instanceFile)).contains(RunningInstance.address(port));
        } finally {
            startPage.close();
        }

        assertThat(RunningInstance.answersAsWardroom(port)).as("nothing listens any more").isFalse();
        assertThat(RunningInstance.find(instanceFile)).isEmpty();
    }

    @Test
    void anotherProgramOnThePortDoesNotAnswerAsWardroom() throws IOException {
        try (ServerSocket otherProgram = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                try (var connection = otherProgram.accept()) {
                    connection.getOutputStream().write(
                            "HTTP/1.1 200 OK\r\nContent-Length: 5\r\nConnection: close\r\n\r\nhello".getBytes());
                } catch (IOException e) {
                    // The test has ended.
                }
            });

            assertThat(RunningInstance.answersAsWardroom(otherProgram.getLocalPort())).isFalse();
        }
    }

    @Test
    void theStartPageShowsTheLogFolderAndReportsTheStart() throws IOException, InterruptedException {
        Path logFolder = dataFolder.resolve("logs & more");
        StartPage startPage = StartPage.open(0, logFolder);
        try (HttpClient client = HttpClient.newHttpClient()) {
            URI address = RunningInstance.address(startPage.port());

            HttpResponse<String> page = client.send(HttpRequest.newBuilder(address).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("Starting…").contains("logs &amp; more")
                    .doesNotContain("logs & more");
            assertThat(page.headers().firstValue("Content-Security-Policy")).isPresent();

            HttpResponse<String> starting = client.send(
                    HttpRequest.newBuilder(address.resolve(StartPage.STATUS_PATH)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(starting.statusCode()).isEqualTo(503);
            assertThat(starting.body()).contains("STARTING");

            startPage.reportFailure();
            assertThat(client.send(HttpRequest.newBuilder(address.resolve(StartPage.STATUS_PATH)).build(),
                    HttpResponse.BodyHandlers.ofString()).body()).contains("FAILED");

            assertThat(client.send(HttpRequest.newBuilder(address.resolve("/api/auth/setup")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).as("nothing else is answered").isEqualTo(404);
        } finally {
            startPage.close();
        }
    }

    @Test
    void theStartPageRefusesAnotherHost() throws IOException, InterruptedException {
        StartPage startPage = StartPage.open(0, dataFolder);
        try (HttpClient client = HttpClient.newHttpClient()) {
            // "localhost" with the right port is allowed; the name of another site is not. The JDK client does not
            // let a test set the header, so the address itself carries the other name.
            URI byName = URI.create("http://localhost:" + startPage.port() + "/");
            assertThat(client.send(HttpRequest.newBuilder(byName).build(), HttpResponse.BodyHandlers.ofString())
                    .statusCode()).isEqualTo(200);
            assertThat(HostCheck.isAllowed("attacker.example:" + startPage.port(), startPage.port())).isFalse();
        } finally {
            startPage.close();
        }
    }

    @Test
    void theStartPageFreesItsPortWhenTheWebServerOfTheApplicationIsAboutToStart() throws IOException {
        StartPage startPage = StartPage.open(0, dataFolder);
        int port = startPage.port();
        assertThat(startPage.getPhase()).as("before the web server of Spring Boot").isLessThan(2147481599);

        startPage.start();

        assertThat(startPage.isClosed()).isTrue();
        try (ServerSocket webServer = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
            assertThat(webServer.isBound()).isTrue();
        }
    }
}
