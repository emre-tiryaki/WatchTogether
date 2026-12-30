package com.watchtogether.room;

/** Declared from the strongest to the weakest group agreement; results are ordered by it. */
public enum Verdict {
    /** Every member of a group of two or more liked it. */
    MATCH,
    /** At least one like and no pass, but not everyone has voted. */
    NO_OBJECTION,
    /** More than half of the group liked it although someone passed. */
    MAJORITY,
    UNDECIDED;

    static Verdict of(int members, int likes, int passes) {
        if (members >= 2 && likes == members) {
            return MATCH;
        }
        if (likes > 0 && passes == 0) {
            return NO_OBJECTION;
        }
        return likes * 2 > members ? MAJORITY : UNDECIDED;
    }
}
