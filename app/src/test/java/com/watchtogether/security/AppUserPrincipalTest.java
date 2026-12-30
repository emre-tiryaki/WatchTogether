package com.watchtogether.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AppUserPrincipalTest {

    private final AppUserPrincipal principal = new AppUserPrincipal(7L, "alice", "$2a$10$hash");

    @Test
    void exposesTheUserToSpringSecurity() {
        assertThat(principal.getUsername()).isEqualTo("alice");
        assertThat(principal.getPassword()).isEqualTo("$2a$10$hash");
        assertThat(principal.getAuthorities()).extracting("authority").containsExactly("ROLE_USER");
    }

    @Test
    void toStringHidesThePasswordHash() {
        assertThat(principal.toString()).contains("7", "alice").doesNotContain("$2a$10$hash");
    }

    @Test
    void jsonHidesThePasswordHash() throws Exception {
        assertThat(new ObjectMapper().writeValueAsString(principal)).contains("alice").doesNotContain("$2a$10$hash");
    }
}
