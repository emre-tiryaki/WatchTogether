package com.watchtogether.web;

import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.user.ProfileView;
import com.watchtogether.user.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    public record ProfileRequest(Set<Integer> genres, Set<Long> liked, Set<Long> watched) {
    }

    private final UserService users;

    public ProfileController(UserService users) {
        this.users = users;
    }

    @GetMapping
    public ProfileView get(@AuthenticationPrincipal AppUserPrincipal user) {
        return users.profile(user.id());
    }

    @PutMapping
    public ProfileView update(@AuthenticationPrincipal AppUserPrincipal user, @RequestBody ProfileRequest body) {
        return users.updateProfile(user.id(), body.genres(), body.liked(), body.watched());
    }
}
