package com.watchtogether.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

/** Logged-in user, stored in the HTTP session. */
public record AppUserPrincipal(long id, String username, @JsonIgnore String passwordHash)
        implements UserDetails, Serializable {

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Override
    @JsonIgnore
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    /** The generated toString would print the password hash. */
    @Override
    public String toString() {
        return "AppUserPrincipal[id=" + id + ", username=" + username + "]";
    }
}
