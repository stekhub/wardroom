package io.github.stekhub.wardroom;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;

/**
 * An integration test (ADR 0030): the whole application with a real SQLite database in an empty data directory below
 * {@code target/test-data}. HTTP requests go through {@code MockMvcTester}. After every test, the stored threads are
 * compared with the articles ({@link TestThreadSummaries}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(TestThreadSummaries.class)
public @interface IntegrationTest {
}
