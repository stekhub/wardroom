package io.github.stekhub.wardroom.articles.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class NewestCursorTest {

    @Test
    void aCursorIsReadBackAsItWasWritten() {
        NewestCursor cursor = new NewestCursor(1_763_450_000_000L, 1201);

        assertThat(NewestCursor.decode(cursor.encode())).contains(cursor);
        assertThat(NewestCursor.decode(new NewestCursor(-5, 1).encode())).contains(new NewestCursor(-5, 1));
    }

    @Test
    void textThatIsNoCursorIsNotAccepted() {
        assertThat(NewestCursor.decode("")).isEmpty();
        assertThat(NewestCursor.decode("not base64 !")).isEmpty();
        assertThat(NewestCursor.decode(encoded("1"))).isEmpty();
        assertThat(NewestCursor.decode(encoded("1,2,3"))).isEmpty();
        assertThat(NewestCursor.decode(encoded("1,x"))).isEmpty();
        assertThat(NewestCursor.decode(encoded("1,99999999999"))).isEmpty();
        assertThat(NewestCursor.decode(encoded("1,2; DROP TABLE article"))).isEmpty();
        assertThat(NewestCursor.decode("A".repeat(200))).isEmpty();
    }

    private static String encoded(String plain) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }
}
