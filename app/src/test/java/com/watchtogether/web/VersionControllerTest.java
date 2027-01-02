package com.watchtogether.web;

import com.watchtogether.security.AppUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = VersionController.class, properties = {"app.version=9.9.9", "app.commit=abc1234"})
class VersionControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void returnsTheConfiguredVersionAndCommit() throws Exception {
        mvc.perform(get("/api/version").with(user(new AppUserPrincipal(7, "alice", "hash"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("9.9.9"))
                .andExpect(jsonPath("$.commit").value("abc1234"));
    }
}
