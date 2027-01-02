package com.watchtogether.web;

import com.jayway.jsonpath.JsonPath;
import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.user.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The API on the real services, with its own H2 database and the seed catalog. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:rest-api;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=", "tmdb.api-key="})
@AutoConfigureMockMvc
class RestApiIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserService users;

    /** Requests commit, so every test uses its own users. */
    private AppUserPrincipal register(String prefix) {
        String username = prefix + SEQUENCE.incrementAndGet();
        return new AppUserPrincipal(users.register(username, "secret1").id(), username, "hash");
    }

    private ResultActions postAs(AppUserPrincipal user, String path) throws Exception {
        return mvc.perform(post(path).with(user(user)).with(csrf()));
    }

    private ResultActions swipe(AppUserPrincipal user, String room, int movieId, String choice) throws Exception {
        return mvc.perform(post(room + "/swipe").with(user(user)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"movieId\":" + movieId + ",\"choice\":\"" + choice + "\"}"));
    }

    private static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    @Test
    void twoUsersSwipeToAMatch() throws Exception {
        AppUserPrincipal alice = register("alice");
        AppUserPrincipal bob = register("bob");

        String code = read(postAs(alice, "/api/rooms").andExpect(status().isCreated()), "$.code");
        String room = "/api/rooms/" + code;

        mvc.perform(get(room).with(user(bob))).andExpect(status().isForbidden());
        postAs(alice, room + "/start").andExpect(status().isConflict());
        postAs(bob, room + "/join")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2));
        mvc.perform(get(room + "/deck").with(user(bob))).andExpect(status().isConflict());
        postAs(bob, room + "/start").andExpect(status().isForbidden());
        postAs(alice, room + "/start")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SWIPING"));

        ResultActions deck = mvc.perform(get(room + "/deck").with(user(alice))).andExpect(status().isOk());
        int deckSize = read(deck, "$.length()");
        int movieId = read(deck, "$[0].id");

        swipe(alice, room, movieId, "WANT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remaining").value(deckSize - 1))
                .andExpect(jsonPath("$.room.status").value("SWIPING"));
        swipe(alice, room, movieId, "WANT").andExpect(status().isConflict());
        mvc.perform(get(room + "/deck").with(user(alice)))
                .andExpect(jsonPath("$.length()").value(deckSize - 1));

        swipe(bob, room, movieId, "WANT").andExpect(jsonPath("$.room.status").value("SWIPING"));
        List<Integer> others = read(mvc.perform(get(room + "/deck").with(user(bob))), "$[*].id");
        for (int other : others) {
            swipe(alice, room, other, "MAYBE").andExpect(status().isOk());
        }
        for (int other : others.subList(1, others.size())) {
            swipe(bob, room, other, "MAYBE").andExpect(jsonPath("$.room.status").value("SWIPING"));
        }
        swipe(bob, room, others.get(0), "MAYBE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.room.status").value("FINISHED"))
                .andExpect(jsonPath("$.room.result.id").value(movieId))
                .andExpect(jsonPath("$.room.unanimous").value(true));
        mvc.perform(get(room).with(user(alice)))
                .andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.result.id").value(movieId));
    }

    @Test
    void savesAndReturnsTheProfile() throws Exception {
        AppUserPrincipal alice = register("alice");

        mvc.perform(put("/api/profile").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"genres\":[28],\"liked\":[27205]}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/profile").with(user(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.genres[0]").value(28))
                .andExpect(jsonPath("$.liked[0].title").value("Inception"))
                .andExpect(jsonPath("$.watched").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{\"genres\":[null]}", "{\"liked\":[null]}", "{\"watched\":[null]}"})
    void nullProfileDataIs400(String json) throws Exception {
        AppUserPrincipal alice = register("alice");

        mvc.perform(put("/api/profile").with(user(alice)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void unknownRouteIs404() throws Exception {
        mvc.perform(get("/api/nope").with(user(new AppUserPrincipal(1, "alice", "hash"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.path").value("/api/nope"));
    }

    @Test
    void versionIsPublic() throws Exception {
        mvc.perform(get("/api/version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").isNotEmpty())
                .andExpect(jsonPath("$.commit").isNotEmpty());
    }
}
