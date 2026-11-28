package io.github.stekhub.wardroom.articles.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** How a search query is split and handed to the full-text index (spec 016). */
class SearchQueryTest {

    @Test
    void aQueryIsSplitIntoWordsAtWhitespace() {
        assertThat(SearchQuery.parse("  generics\tand   erasure ").terms())
                .containsExactly("generics", "and", "erasure");
        assertThat(SearchQuery.parse("   ").terms()).isEmpty();
    }

    @Test
    void textInQuotesIsOnePhrase() {
        assertThat(SearchQuery.parse("java \"compile  time\" erasure").terms())
                .containsExactly("java", "compile  time", "erasure");
        assertThat(SearchQuery.parse("\"\" \" \"").terms()).isEmpty();
    }

    @Test
    void aQuoteWithoutItsEndEndsWithTheQuery() {
        assertThat(SearchQuery.parse("java \"compile time").terms()).containsExactly("java", "compile time");
    }

    @Test
    void aQuoteInsideAWordSplitsIt() {
        assertThat(SearchQuery.parse("a\"b c\"d").terms()).containsExactly("a", "b c", "d");
    }

    @Test
    void everyTermIsAQuotedStringOfTheIndex() {
        assertThat(SearchQuery.parse("java \"compile time\"").toMatchExpression())
                .isEqualTo("\"java\" \"compile time\"");
        assertThat(SearchQuery.parse("NEAR(a b) subject:x c* -d AND").toMatchExpression())
                .isEqualTo("\"NEAR(a\" \"b)\" \"subject:x\" \"c*\" \"-d\" \"AND\"");
    }

    @Test
    void termsWithoutALetterOrDigitAreLeftOutOfTheExpression() {
        assertThat(SearchQuery.parse("java * : ( ) 25").toMatchExpression()).isEqualTo("\"java\" \"25\"");
        assertThat(SearchQuery.parse("* : ( )").toMatchExpression()).isEmpty();
    }

    @Test
    void aQuoteThatReachesATermIsDoubled() {
        assertThat(new SearchQuery(java.util.List.of("say \"hi\"")).toMatchExpression())
                .isEqualTo("\"say \"\"hi\"\"\"");
    }
}
