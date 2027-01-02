package com.watchtogether.web;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.ConflictException;
import com.watchtogether.error.ForbiddenException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.movie.Movie;
import com.watchtogether.room.MemberView;
import com.watchtogether.room.RoomService;
import com.watchtogether.room.RoomSummary;
import com.watchtogether.room.RoomView;
import com.watchtogether.room.SwipeOutcome;
import com.watchtogether.security.AppUserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RoomController.class)
class RoomControllerTest {

    private static final AppUserPrincipal ALICE = new AppUserPrincipal(7, "alice", "hash");
    private static final String CODE = "ABC234";
    private static final Movie MOVIE = new Movie(27205, "Inception", "", null, 2010, List.of(28), 8.4);

    @Autowired
    private MockMvc mvc;
    @MockBean
    private RoomService rooms;

    private static RoomView view(RoomStatus status, Movie result) {
        return new RoomView(CODE, status, "alice", List.of(new MemberView("alice", true, 0, false)), 20, result,
                result != null, 1);
    }

    private static MockHttpServletRequestBuilder swipe(String json) {
        return post("/api/rooms/{code}/swipe", CODE).with(user(ALICE)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void createReturns201WithTheRoom() throws Exception {
        when(rooms.create(7)).thenReturn(view(RoomStatus.LOBBY, null));

        mvc.perform(post("/api/rooms").with(user(ALICE)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(CODE))
                .andExpect(jsonPath("$.status").value("LOBBY"))
                .andExpect(jsonPath("$.host").value("alice"))
                .andExpect(jsonPath("$.members[0].username").value("alice"))
                .andExpect(jsonPath("$.members[0].host").value(true));
    }

    @Test
    void getReturnsTheRoom() throws Exception {
        when(rooms.get(CODE, 7)).thenReturn(view(RoomStatus.SWIPING, null));

        mvc.perform(get("/api/rooms/{code}", CODE).with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SWIPING"))
                .andExpect(jsonPath("$.deckSize").value(20));
    }

    @Test
    void getReturns404ForAnUnknownRoom() throws Exception {
        when(rooms.get(CODE, 7)).thenThrow(new NotFoundException("Room not found"));

        mvc.perform(get("/api/rooms/{code}", CODE).with(user(ALICE)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Room not found"))
                .andExpect(jsonPath("$.path").value("/api/rooms/" + CODE));
    }

    @Test
    void joinReturnsTheRoom() throws Exception {
        when(rooms.join(CODE, 7)).thenReturn(view(RoomStatus.LOBBY, null));

        mvc.perform(post("/api/rooms/{code}/join", CODE).with(user(ALICE)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(CODE));
    }

    @Test
    void joinReturns409WhenTheRoomIsFull() throws Exception {
        when(rooms.join(CODE, 7)).thenThrow(new ConflictException("Room is full"));

        mvc.perform(post("/api/rooms/{code}/join", CODE).with(user(ALICE)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Room is full"));
    }

    @Test
    void listReturnsTheRoomsOfTheUser() throws Exception {
        when(rooms.list(7)).thenReturn(List.of(new RoomSummary(CODE, RoomStatus.FINISHED,
                Instant.parse("2027-01-01T20:00:00Z"), List.of("alice", "bob"), MOVIE)));

        mvc.perform(get("/api/rooms").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value(CODE))
                .andExpect(jsonPath("$[0].createdAt").value("2027-01-01T20:00:00Z"))
                .andExpect(jsonPath("$[0].members[1]").value("bob"))
                .andExpect(jsonPath("$[0].result.title").value("Inception"));
    }

    @Test
    void removingAMemberReturns204() throws Exception {
        mvc.perform(delete("/api/rooms/{code}/members/{name}", CODE, "bob").with(user(ALICE)).with(csrf()))
                .andExpect(status().isNoContent());

        verify(rooms).removeMember(CODE, 7, "bob");
    }

    @Test
    void startReturnsTheRoom() throws Exception {
        when(rooms.start(CODE, 7)).thenReturn(view(RoomStatus.SWIPING, null));

        mvc.perform(post("/api/rooms/{code}/start", CODE).with(user(ALICE)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SWIPING"));
    }

    @Test
    void startReturns403ForANonHost() throws Exception {
        when(rooms.start(CODE, 7)).thenThrow(new ForbiddenException("Only the host can start the room"));

        mvc.perform(post("/api/rooms/{code}/start", CODE).with(user(ALICE)).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Only the host can start the room"));
    }

    @Test
    void deckReturnsTheRemainingMovies() throws Exception {
        when(rooms.remainingDeck(CODE, 7)).thenReturn(List.of(MOVIE));

        mvc.perform(get("/api/rooms/{code}/deck", CODE).with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(27205))
                .andExpect(jsonPath("$[0].title").value("Inception"));
    }

    @Test
    void deckReturns409BeforeTheStart() throws Exception {
        when(rooms.remainingDeck(CODE, 7)).thenThrow(new ConflictException("Room has not started yet"));

        mvc.perform(get("/api/rooms/{code}/deck", CODE).with(user(ALICE))).andExpect(status().isConflict());
    }

    @ParameterizedTest
    @EnumSource(Choice.class)
    void swipeRecordsTheVote(Choice choice) throws Exception {
        when(rooms.swipe(CODE, 7, 27205, choice))
                .thenReturn(new SwipeOutcome(3, view(RoomStatus.FINISHED, MOVIE)));

        mvc.perform(swipe("{\"movieId\":27205,\"choice\":\"" + choice + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remaining").value(3))
                .andExpect(jsonPath("$.room.result.id").value(27205))
                .andExpect(jsonPath("$.room.unanimous").value(true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"movieId\":1}", "{\"choice\":\"WANT\"}", "{\"movieId\":null,\"choice\":\"WANT\"}",
            "{\"movieId\":1,\"choice\":null}", "{\"movieId\":\"abc\",\"choice\":\"WANT\"}", "{\"movieId\":1,\"choice\":\"LOVE\"}", "null", "", "{not json"})
    void swipeReturns400ForAnIncompleteOrMalformedBody(String json) throws Exception {
        mvc.perform(swipe(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/api/rooms/" + CODE + "/swipe"));
        verifyNoInteractions(rooms);
    }

    @Test
    void swipeReturns400ForAMovieOutsideTheDeck() throws Exception {
        when(rooms.swipe(any(), anyLong(), anyLong(), any()))
                .thenThrow(new BadRequestException("Movie is not in this room's deck"));

        mvc.perform(swipe("{\"movieId\":1,\"choice\":\"WANT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Movie is not in this room's deck"));
    }
}
