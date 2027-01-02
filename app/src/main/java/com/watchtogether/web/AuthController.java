package com.watchtogether.web;

import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.security.LoginThrottle;
import com.watchtogether.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Credentials(String username, String password) {
    }

    public record Me(long id, String username) {
    }

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final UserService users;
    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository contexts;
    private final LoginThrottle throttle;

    public AuthController(UserService users, AuthenticationManager authenticationManager,
                          SessionAuthenticationStrategy sessionStrategy, SecurityContextRepository contexts,
                          LoginThrottle throttle) {
        this.users = users;
        this.authenticationManager = authenticationManager;
        this.sessionStrategy = sessionStrategy;
        this.contexts = contexts;
        this.throttle = throttle;
    }

    /** Creates the account and logs in. 201. */
    @PostMapping("/register")
    public ResponseEntity<Me> register(@RequestBody Credentials body, HttpServletRequest request,
                                       HttpServletResponse response) {
        users.register(body.username(), body.password());
        return ResponseEntity.status(HttpStatus.CREATED).body(login(body, request, response));
    }

    /** 200 with the user, 401 on bad credentials, 429 after too many of them. */
    @PostMapping("/login")
    public Me login(@RequestBody Credentials body, HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication = authenticate(body, request.getRemoteAddr());
        sessionStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return me((AppUserPrincipal) authentication.getPrincipal());
    }

    private Authentication authenticate(Credentials body, String address) {
        throttle.check(body.username(), address);
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(body.username(), body.password()));
            throttle.succeeded(body.username(), address);
            return authentication;
        } catch (BadCredentialsException e) {
            throttle.failed(body.username(), address);
            throw e;
        }
    }

    /**
     * Public. Sets the XSRF-TOKEN cookie if the browser has none, so there is no body. 204.
     * Logout clears that cookie: call this again before the next POST, such as a new login.
     */
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf() {
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal AppUserPrincipal user) {
        return new Me(user.id(), user.username());
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> badCredentials(HttpServletRequest request) {
        return error(HttpStatus.UNAUTHORIZED, "Wrong username or password", request);
    }

    /** The user lookup itself failed, for example the database is down. Unhandled, it would become a 401. */
    @ExceptionHandler(AuthenticationServiceException.class)
    public ResponseEntity<ApiError> loginUnavailable(AuthenticationServiceException e, HttpServletRequest request) {
        log.error("Login failed because the user lookup failed", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Login is unavailable, try again later", request);
    }

    private static ResponseEntity<ApiError> error(HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ApiError(status.value(), status.getReasonPhrase(),
                message, request.getRequestURI(), Instant.now()));
    }
}
