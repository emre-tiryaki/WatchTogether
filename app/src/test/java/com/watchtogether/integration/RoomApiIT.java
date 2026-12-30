package com.watchtogether.integration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.watchtogether.PostgresConfiguration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Exercises controller, service, repository and a real PostgreSQL together, on the bundled demo catalog. */
@SpringBootTest(properties = "tmdb.token=")
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
class RoomApiIT {

    private record Client(String code, String token) {
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("Two members liking the same movie get a match")
    void match() throws Exception {
        Client host = createRoom("{}");
        Client guest = join(host.code(), "Banu");
        int movie = firstMovie(host);

        vote(host, movie, true).andExpect(status().isNoContent());
        view(guest).andExpect(jsonPath("$.results[0].verdict").value("NO_OBJECTION"));
        vote(guest, movie, true).andExpect(status().isNoContent());

        view(host)
                .andExpect(jsonPath("$.results[0].movie.id").value(movie))
                .andExpect(jsonPath("$.results[0].verdict").value("MATCH"))
                .andExpect(jsonPath("$.results[0].ballots[*].liked").value(contains(true, true)))
                .andExpect(jsonPath("$.deck[*].id").value(not(hasItem(movie))));
    }

    @Test
    @DisplayName("A member joining later turns a match back into an open movie")
    void lateJoiner() throws Exception {
        Client host = createRoom("{}");
        Client guest = join(host.code(), "Banu");
        int movie = firstMovie(host);
        vote(host, movie, true);
        vote(guest, movie, true);

        Client late = join(host.code(), "Cem");

        view(late)
                .andExpect(jsonPath("$.results[0].verdict").value("NO_OBJECTION"))
                .andExpect(jsonPath("$.deck[0].id").value(movie));
    }

    @Test
    @DisplayName("A vote can be changed and taken back")
    void changeAndUndoVote() throws Exception {
        Client host = createRoom("{}");
        int movie = firstMovie(host);

        vote(host, movie, true);
        vote(host, movie, false);
        view(host).andExpect(jsonPath("$.results").value(empty())).andExpect(jsonPath("$.me.voteCount").value(1));

        mvc.perform(as(host, delete("/api/rooms/{code}/votes/{id}", host.code(), movie)))
                .andExpect(status().isNoContent());
        view(host)
                .andExpect(jsonPath("$.me.voteCount").value(0))
                .andExpect(jsonPath("$.deck[*].id").value(hasItem(movie)));
    }

    @Test
    @DisplayName("A watched movie is not suggested or votable again")
    void watched() throws Exception {
        Client host = createRoom("{}");
        int movie = firstMovie(host);
        vote(host, movie, true);

        mvc.perform(as(host, put("/api/rooms/{code}/watched/{id}", host.code(), movie)))
                .andExpect(status().isNoContent());

        view(host)
                .andExpect(jsonPath("$.results").value(empty()))
                .andExpect(jsonPath("$.deck[*].id").value(not(hasItem(movie))))
                .andExpect(jsonPath("$.watched[*].id").value(contains(movie)));
        vote(host, movie, true).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Changing the filters hides movies outside them, and only the host may do it")
    void filters() throws Exception {
        Client host = createRoom("{}");
        Client guest = join(host.code(), "Banu");
        String body = "{\"maxRuntime\":100}";

        mvc.perform(as(guest, put("/api/rooms/{code}/filters", host.code())).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(as(host, put("/api/rooms/{code}/filters", host.code())).content(body))
                .andExpect(status().isNoContent());

        view(guest)
                .andExpect(jsonPath("$.filters.maxRuntime").value(100))
                .andExpect(jsonPath("$.deck").value(hasSize(greaterThan(0))))
                .andExpect(jsonPath("$.deck[*].runtime").value(everyItem(lessThanOrEqualTo(100))));
    }

    @Test
    @DisplayName("Loading more movies extends the deck until the catalog is exhausted")
    void loadMore() throws Exception {
        Client host = createRoom("{}");
        int before = deckSize(host);

        mvc.perform(as(host, post("/api/rooms/{code}/movies", host.code()))).andExpect(status().isNoContent());

        assertThat(deckSize(host)).isGreaterThan(before);
        view(host).andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test
    @DisplayName("Rejected requests explain what is wrong")
    void errors() throws Exception {
        Client host = createRoom("{}");
        Client other = createRoom("{}");

        mvc.perform(get("/api/rooms/{code}", host.code())).andExpect(status().isUnauthorized());
        mvc.perform(as(other, get("/api/rooms/{code}", host.code()))).andExpect(status().isUnauthorized());
        mvc.perform(as(host, get("/api/rooms/NOROOM"))).andExpect(status().isNotFound());
        vote(host, 424242, true).andExpect(status().isNotFound());
        joinRequest(host.code(), "ALI").andExpect(status().isConflict());
        joinRequest(host.code(), " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Takma ad boş olamaz."));
        createRequest("{\"yearFrom\":2010,\"yearTo\":2000}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Başlangıç yılı bitiş yılından büyük olamaz."));
        createRequest("{\"yearTo\":1950}").andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("Member tokens are stored hashed and no table is in the public schema or without RLS")
    void databaseSecurity() throws Exception {
        Client host = createRoom("{}");

        assertThat(jdbc.sql("select token_hash from members").query(String.class).list())
                .isNotEmpty().doesNotContain(host.token());
        assertThat(jdbc.sql("""
                select tablename from pg_tables
                where schemaname = 'watchtogether' and rowsecurity
                """).query(String.class).list())
                .containsExactlyInAnyOrder("rooms", "members", "movies", "room_movies", "votes");
        assertThat(jdbc.sql("select tablename from pg_tables where schemaname = 'public'")
                .query(String.class).list()).isEmpty();
    }

    @Test
    @DisplayName("Members are listed with their vote counts")
    void members() throws Exception {
        Client host = createRoom("{}");
        join(host.code(), "Banu");
        vote(host, firstMovie(host), true);

        view(host)
                .andExpect(jsonPath("$.members[*].nickname").value(containsInAnyOrder("Ali", "Banu")))
                .andExpect(jsonPath("$.members[0].voteCount").value(1));
    }

    private Client createRoom(String filters) throws Exception {
        return client(createRequest(filters).andExpect(status().isCreated()));
    }

    private ResultActions createRequest(String filters) throws Exception {
        return mvc.perform(post("/api/rooms").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Movie night\",\"nickname\":\"Ali\",\"filters\":" + filters + "}"));
    }

    private Client join(String code, String nickname) throws Exception {
        return client(joinRequest(code, nickname).andExpect(status().isCreated()));
    }

    private ResultActions joinRequest(String code, String nickname) throws Exception {
        return mvc.perform(post("/api/rooms/{code}/members", code).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"" + nickname + "\"}"));
    }

    private static Client client(ResultActions result) throws Exception {
        String json = result.andReturn().getResponse().getContentAsString();
        return new Client(JsonPath.read(json, "$.code"), JsonPath.read(json, "$.memberToken"));
    }

    private ResultActions vote(Client client, int movie, boolean liked) throws Exception {
        return mvc.perform(as(client, put("/api/rooms/{code}/votes/{id}", client.code(), movie))
                .content("{\"liked\":" + liked + "}"));
    }

    private ResultActions view(Client client) throws Exception {
        return mvc.perform(as(client, get("/api/rooms/{code}", client.code()))).andExpect(status().isOk());
    }

    private int firstMovie(Client client) throws Exception {
        return JsonPath.read(view(client).andReturn().getResponse().getContentAsString(), "$.deck[0].id");
    }

    private int deckSize(Client client) throws Exception {
        List<?> deck = JsonPath.read(view(client).andReturn().getResponse().getContentAsString(), "$.deck");
        return deck.size();
    }

    private static MockHttpServletRequestBuilder as(Client client, MockHttpServletRequestBuilder request) {
        return request.header("X-Member-Token", client.token()).contentType(MediaType.APPLICATION_JSON);
    }
}
