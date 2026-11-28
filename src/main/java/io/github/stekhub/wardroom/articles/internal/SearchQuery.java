package io.github.stekhub.wardroom.articles.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What the owner typed into the search field, split into words and phrases (spec 016). Pure: no database access.
 *
 * @param terms the words and phrases, in the order they were typed; a phrase keeps its spaces
 */
record SearchQuery(List<String> terms) {

    static final int MAX_LENGTH = 200;
    static final int MAX_TERMS = 10;

    private static final char QUOTE = '"';

    /**
     * Splits a query at whitespace; text in quotes is one phrase. A quote without its end counts as ending with
     * the query.
     *
     * @param text what the owner typed; untrusted
     */
    static SearchQuery parse(String text) {
        List<String> terms = new ArrayList<>();
        StringBuilder term = new StringBuilder();
        boolean inQuotes = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == QUOTE) {
                addTerm(terms, term);
                inQuotes = !inQuotes;
            } else if (Character.isWhitespace(character) && !inQuotes) {
                addTerm(terms, term);
            } else {
                term.append(character);
            }
        }
        addTerm(terms, term);
        return new SearchQuery(List.copyOf(terms));
    }

    private static void addTerm(List<String> terms, StringBuilder term) {
        String stripped = term.toString().strip();
        if (!stripped.isEmpty()) {
            terms.add(stripped);
        }
        term.setLength(0);
    }

    /**
     * @return the query as an expression of the full-text index in which every term is a quoted string, so nothing
     *         the owner typed is read as an operator; all terms must match. Empty text when no term has a letter
     *         or a digit: such a query finds nothing
     */
    String toMatchExpression() {
        return terms.stream()
                // The index knows only letters and digits; a string without them would be an empty phrase.
                .filter(term -> term.codePoints().anyMatch(Character::isLetterOrDigit))
                .map(term -> QUOTE + term.replace("\"", "\"\"") + QUOTE)
                .collect(Collectors.joining(" "));
    }
}
