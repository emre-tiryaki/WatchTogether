package com.watchtogether.security;

import com.watchtogether.domain.User;
import com.watchtogether.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppUserDetailsServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final AppUserDetailsService service = new AppUserDetailsService(users);

    /** Registration trims the name, so login accepts the same input. */
    @ParameterizedTest
    @ValueSource(strings = {"aLICE", "  aLICE "})
    void loadsTheUserWithTheStoredSpelling(String typed) {
        User user = new User("Alice", "hash");
        user.setId(7L);
        when(users.findByUsernameIgnoreCase("aLICE")).thenReturn(Optional.of(user));

        assertThat(service.loadUserByUsername(typed)).isEqualTo(new AppUserPrincipal(7L, "Alice", "hash"));
    }

    @Test
    void unknownUserIsNotFound() {
        when(users.findByUsernameIgnoreCase("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadUserByUsername("ghost")).isInstanceOf(UsernameNotFoundException.class);
    }
}
