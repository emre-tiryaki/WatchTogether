package com.watchtogether.web;

import com.watchtogether.security.AppUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Credentials(String username, String password) {
    }

    public record Me(long id, String username) {
    }

    /** Creates the account and logs in. 201. */
    @PostMapping("/register")
    public ResponseEntity<Me> register(@RequestBody Credentials body, HttpServletRequest request,
                                       HttpServletResponse response) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** 200 with the user, 401 on bad credentials. */
    @PostMapping("/login")
    public Me login(@RequestBody Credentials body, HttpServletRequest request, HttpServletResponse response) {
        throw new UnsupportedOperationException("not implemented");
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal AppUserPrincipal user) {
        throw new UnsupportedOperationException("not implemented");
    }
}
