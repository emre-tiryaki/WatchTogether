package com.watchtogether.domain;

/** What a member says about a movie of the deck. */
public enum Choice {
    /** Wants to watch it. */
    WANT,
    /** Has not seen it and would not mind watching it. */
    MAYBE,
    /** Has already seen it. */
    WATCHED,
    /** Does not want to watch it. */
    NO
}
