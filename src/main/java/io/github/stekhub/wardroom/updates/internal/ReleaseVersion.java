package io.github.stekhub.wardroom.updates.internal;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The version of a release, as {@code major.minor.patch} (spec 025). A version with anything else in it, such as
 * {@code 1.1.0-SNAPSHOT} or {@code 1.1.0-rc1}, is not a release version.
 */
record ReleaseVersion(int major, int minor, int patch) implements Comparable<ReleaseVersion> {

    private static final Pattern VERSION = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})");
    private static final String TAG_PREFIX = "v";
    private static final Comparator<ReleaseVersion> ORDER = Comparator.comparingInt(ReleaseVersion::major)
            .thenComparingInt(ReleaseVersion::minor)
            .thenComparingInt(ReleaseVersion::patch);

    /** @return the version, or nothing when the text is not of the form {@code 1.2.3} */
    static Optional<ReleaseVersion> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher matcher = VERSION.matcher(text);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ReleaseVersion(Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))));
    }

    /** @return the version of a release tag, or nothing when the tag is not of the form {@code v1.2.3} */
    static Optional<ReleaseVersion> ofTag(String tagName) {
        if (tagName == null || !tagName.startsWith(TAG_PREFIX)) {
            return Optional.empty();
        }
        return parse(tagName.substring(TAG_PREFIX.length()));
    }

    boolean isNewerThan(ReleaseVersion other) {
        return compareTo(other) > 0;
    }

    @Override
    public int compareTo(ReleaseVersion other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch;
    }
}
