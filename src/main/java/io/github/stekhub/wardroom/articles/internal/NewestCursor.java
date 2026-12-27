package io.github.stekhub.wardroom.articles.internal;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/**
 * The place in the list of the newest articles after which the next page begins (spec 021): the date and the ID of
 * the last article of a page. The browser gets it as opaque text and sends it back unchanged.
 *
 * @param date      the date of the last article, in UTC milliseconds
 * @param articleId the ID of the last article, which makes the place unique
 */
record NewestCursor(long date, int articleId) {

    private static final String SEPARATOR = ",";

    /** Longer text is not looked at. */
    private static final int MAX_LENGTH = 100;

    String encode() {
        String plain = date + SEPARATOR + articleId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param text what the browser sent; untrusted
     * @return the cursor, or empty when the text is not a cursor of this list
     */
    static Optional<NewestCursor> decode(String text) {
        if (text.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        try {
            String plain = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
            String[] parts = plain.split(SEPARATOR, -1);
            if (parts.length != 2) {
                return Optional.empty();
            }
            return Optional.of(new NewestCursor(Long.parseLong(parts[0]), Integer.parseInt(parts[1])));
        } catch (IllegalArgumentException e) {
            // Not Base64, or not numbers.
            return Optional.empty();
        }
    }
}
