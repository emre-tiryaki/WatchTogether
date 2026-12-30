package com.watchtogether.web;

import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.movie.Movie;
import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.user.ProfileView;
import com.watchtogether.user.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProfileController.class)
class ProfileControllerTest {

    private static final AppUserPrincipal ALICE = new AppUserPrincipal(7, "alice", "hash");
    private static final ProfileView PROFILE = new ProfileView(7, "alice", Set.of(28),
            List.of(new Movie(27205, "Inception", "", null, 2010, List.of(28), 8.4)), List.of());

    @Autowired
    private MockMvc mvc;
    @MockBean
    private UserService users;

    private static MockHttpServletRequestBuilder update(String json) {
        return put("/api/profile").with(user(ALICE)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void returnsTheProfileOfTheCurrentUser() throws Exception {
        when(users.profile(7)).thenReturn(PROFILE);

        mvc.perform(get("/api/profile").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.genres[0]").value(28))
                .andExpect(jsonPath("$.liked[0].id").value(27205))
                .andExpect(jsonPath("$.watched").isEmpty());
    }

    @Test
    void returns404WhenTheUserNoLongerExists() throws Exception {
        when(users.profile(7)).thenThrow(new NotFoundException("User not found"));

        mvc.perform(get("/api/profile").with(user(ALICE))).andExpect(status().isNotFound());
    }

    @Test
    void updatesTheProfileOfTheCurrentUser() throws Exception {
        when(users.updateProfile(7, Set.of(28), Set.of(27205L), Set.of(603L))).thenReturn(PROFILE);

        mvc.perform(update("{\"genres\":[28],\"liked\":[27205],\"watched\":[603]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7));
    }

    @Test
    void returns400WhenTheServiceRejectsTheProfile() throws Exception {
        when(users.updateProfile(7, Set.of(1), null, null)).thenThrow(new BadRequestException("Unknown genre"));

        mvc.perform(update("{\"genres\":[1]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown genre"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "", "[]", "{\"genres\":28}", "{\"liked\":[\"abc\"]}", "{not json"})
    void returns400ForAMissingOrMalformedBody(String json) throws Exception {
        mvc.perform(update(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(users);
    }
}
