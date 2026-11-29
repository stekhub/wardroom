package io.github.stekhub.wardroom.articles.internal;

/** The orders a thread list can have (spec 008, "Sorting" and "Date view"). */
enum ThreadOrder {

    /** By the date of the card article, newest first. */
    NEWEST,

    /** By the date of the card article, oldest first: {@link #NEWEST} the other way round. */
    OLDEST,

    /** By latest activity, newest first. */
    ACTIVITY,

    /** By message count, highest first; ties by latest activity. */
    DISCUSSED,

    /** By message count, lowest first: {@link #DISCUSSED} the other way round. */
    LEAST_DISCUSSED,

    /** The date view: by the date of the card article, newest first. */
    UNTIL_DATE;

    /** @return whether the list begins with the lowest sort keys */
    boolean ascending() {
        return this == OLDEST || this == LEAST_DISCUSSED;
    }

    /** @return whether the first sort key is the message count */
    boolean byMessageCount() {
        return this == DISCUSSED || this == LEAST_DISCUSSED;
    }
}
