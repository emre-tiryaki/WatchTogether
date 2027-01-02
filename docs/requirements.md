# WatchTogether functional requirements

This file is the specification the AI test agent reads before it plans scenarios. The ids are used in the
agent's report and in its rule checks (`ai-agent/.../Oracle.java`).

An objection is a vote of NO (does not want it) or WATCHED (has seen it already).

- R1: Only the host can start the voting, only once, and only when the room has at least two members.
- R2: Nobody can join a room after its voting has started.
- R3: A member's deck contains exactly the movies of the room that this member has not voted on.
- R4: Votes are accepted only while the room is voting, and a member votes on each movie at most once.
- R5: The room finishes exactly when every current member has voted on every movie, not earlier and not later.
- R6: The chosen movie has the fewest objections. No movie is chosen when everybody objects to every movie.
- R7: The result is unanimous if and only if nobody objected to the chosen movie.
- R8: A member can leave and the host can remove others, until the room is finished. Their votes stop counting. Guests
  cannot remove others. When the host leaves, the member who joined next becomes the host.
