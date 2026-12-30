# WatchTogether functional requirements

This file is the specification the AI test agent reads before it plans scenarios. The ids are used in the
agent's report and in its rule checks (`ai-agent/.../Oracle.java`).

- R1: A movie that any current member passed is never shown as a MATCH.
- R2: A movie is a MATCH if and only if the room has at least two members and every member liked it.
- R3: A movie marked as watched disappears from every deck and from the results, and can no longer be voted on.
- R4: A movie outside the room's current filters is not shown in any deck or in the results.
- R5: A member's deck contains exactly the movies that member has not voted on; taking a vote back returns the movie.
- R6: When a new member joins, existing matches stop being matches until the new member likes them too.
- R7: Results are ordered MATCH, then NO_OBJECTION (likes and no pass), then MAJORITY (more than half liked it).
- R8: Only the host can change the filters; other members are refused.
