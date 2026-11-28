package io.github.stekhub.wardroom.articles.internal;

import java.util.ArrayList;
import java.util.List;

/** The excerpt of a search result (spec 016). Pure: no database access. */
final class SearchExcerpt {

    private SearchExcerpt() {
    }

    /**
     * A piece of an excerpt.
     *
     * @param text  untrusted text
     * @param match whether the piece is a word that was searched for
     */
    record Part(String text, boolean match) {
    }

    /**
     * @param snippet   a part of the text with {@link SearchRepository#MATCH_START} and
     *                  {@link SearchRepository#MATCH_END} around the words that were found, or {@code null}
     * @param textStart the beginning of the cached text, or {@code null}
     * @return the excerpt around the words found; when the text has none of them, the start of the text as on the
     *         thread cards; {@code null} without text
     */
    static List<Part> of(String snippet, String textStart) {
        if (snippet == null || !snippet.contains(SearchRepository.MATCH_START)) {
            String start = Excerpt.of(textStart);
            return start == null ? null : List.of(new Part(start, false));
        }
        List<Part> parts = new ArrayList<>();
        // Every run of whitespace is one space, as on the cards.
        String text = snippet.replaceAll("\\s+", " ").strip();
        int position = 0;
        while (position < text.length()) {
            int matchStart = text.indexOf(SearchRepository.MATCH_START, position);
            if (matchStart < 0) {
                addPart(parts, text.substring(position), false);
                break;
            }
            addPart(parts, text.substring(position, matchStart), false);
            int matchEnd = text.indexOf(SearchRepository.MATCH_END, matchStart);
            if (matchEnd < 0) {
                matchEnd = text.length();
            }
            addPart(parts, text.substring(matchStart + 1, matchEnd), true);
            position = matchEnd + 1;
        }
        return List.copyOf(parts);
    }

    private static void addPart(List<Part> parts, String text, boolean match) {
        // A marker that the text of an article had itself is never shown.
        String clean = text.replace(SearchRepository.MATCH_START, "").replace(SearchRepository.MATCH_END, "");
        if (!clean.isEmpty()) {
            parts.add(new Part(clean, match));
        }
    }
}
