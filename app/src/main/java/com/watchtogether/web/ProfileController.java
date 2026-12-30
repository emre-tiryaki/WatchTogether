package com.watchtogether.web;

import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.user.ProfileView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    public record ProfileRequest(Set<Integer> genres, Set<Long> liked, Set<Long> watched) {
    }

    @GetMapping
    public ProfileView get(@AuthenticationPrincipal AppUserPrincipal user) {
        throw new UnsupportedOperationException("not implemented");
    }

    @PutMapping
    public ProfileView update(@AuthenticationPrincipal AppUserPrincipal user, @RequestBody ProfileRequest body) {
        throw new UnsupportedOperationException("not implemented");
    }
}
