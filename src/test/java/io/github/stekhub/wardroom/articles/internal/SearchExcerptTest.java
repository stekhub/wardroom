package io.github.stekhub.wardroom.articles.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.articles.internal.SearchExcerpt.Part;
import org.junit.jupiter.api.Test;

/** The parts of the excerpt of a search result (spec 016). */
class SearchExcerptTest {

    private static final String START = SearchRepository.MATCH_START;
    private static final String END = SearchRepository.MATCH_END;

    @Test
    void theMarkedWordsArePartsOfTheirOwn() {
        assertThat(SearchExcerpt.of("...the type is " + START + "erased" + END + " at compile time...", "ignored"))
                .containsExactly(new Part("...the type is ", false), new Part("erased", true),
                        new Part(" at compile time...", false));
    }

    @Test
    void aMatchAtTheStartAndTwoMatchesInARow() {
        assertThat(SearchExcerpt.of(START + "compile" + END + " " + START + "time" + END, null))
                .containsExactly(new Part("compile", true), new Part(" ", false), new Part("time", true));
    }

    @Test
    void everyRunOfWhitespaceIsOneSpace() {
        assertThat(SearchExcerpt.of("  first\n\nline\t" + START + "found" + END + "\n", null))
                .containsExactly(new Part("first line ", false), new Part("found", true));
    }

    @Test
    void withoutAMarkedWordTheExcerptIsTheStartOfTheTextAsOnTheCards() {
        assertThat(SearchExcerpt.of("> quoted\nown text", "> quoted\nown   text\n-- \nsignature"))
                .containsExactly(new Part("own text", false));
        assertThat(SearchExcerpt.of(null, "own text")).containsExactly(new Part("own text", false));
    }

    @Test
    void withoutTextThereIsNoExcerpt() {
        assertThat(SearchExcerpt.of(null, null)).isNull();
        assertThat(SearchExcerpt.of("", "> only quoted")).isNull();
    }

    @Test
    void aMarkerWithoutItsEndReachesToTheEndOfTheText() {
        assertThat(SearchExcerpt.of("a " + START + "b", null))
                .containsExactly(new Part("a ", false), new Part("b", true));
    }
}
