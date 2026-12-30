package com.watchtogether.web;

import com.watchtogether.error.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private static final String SECRET = "secret-internal-detail";

    @RestController
    static class ProbeController {

        private RuntimeException failure;

        @GetMapping("/probe")
        String fail() {
            throw failure;
        }

        @PostMapping("/body")
        Map<String, Object> body(@RequestBody Map<String, Object> body) {
            return body;
        }

        @GetMapping("/param")
        int param(@RequestParam int n) {
            return n;
        }
    }

    private final ProbeController probe = new ProbeController();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(probe)
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    private ResultActions failWith(RuntimeException failure) throws Exception {
        probe.failure = failure;
        return mvc.perform(get("/probe"));
    }

    private static void expectError(ResultActions result, int status, String error) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.error").value(error))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(content().string(not(containsString(SECRET))));
    }

    @Test
    void apiExceptionKeepsItsStatusAndMessage() throws Exception {
        ResultActions result = failWith(new ConflictException("Room is full"));

        expectError(result, 409, "Conflict");
        result.andExpect(jsonPath("$.message").value("Room is full"))
                .andExpect(jsonPath("$.path").value("/probe"));
    }

    @Test
    void unexpectedExceptionIsLoggedAndHidden(CapturedOutput output) throws Exception {
        expectError(failWith(new IllegalStateException(SECRET)), 500, "Internal Server Error");

        assertThat(output).contains("IllegalStateException: " + SECRET, "\tat ");
    }

    @Test
    void dataIntegrityViolationIsAConflict() throws Exception {
        expectError(failWith(new DataIntegrityViolationException(SECRET)), 409, "Conflict");
    }

    @Test
    void authenticationExceptionIs401() throws Exception {
        expectError(failWith(new BadCredentialsException(SECRET)), 401, "Unauthorized");
    }

    @Test
    void authenticationBackendFailureIsLogged(CapturedOutput output) throws Exception {
        expectError(failWith(new InternalAuthenticationServiceException(SECRET)), 401, "Unauthorized");

        assertThat(output).contains(SECRET);
    }

    @Test
    void accessDeniedExceptionIs403() throws Exception {
        expectError(failWith(new AccessDeniedException(SECRET)), 403, "Forbidden");
    }

    @Test
    void malformedJsonIs400() throws Exception {
        expectError(mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{" + SECRET)),
                400, "Bad Request");
    }

    @Test
    void missingBodyIs400() throws Exception {
        expectError(mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON)), 400, "Bad Request");
    }

    @Test
    void wrongParameterTypeIs400() throws Exception {
        expectError(mvc.perform(get("/param").param("n", "abc")), 400, "Bad Request");
    }

    @Test
    void missingParameterIs400() throws Exception {
        expectError(mvc.perform(get("/param")), 400, "Bad Request");
    }

    @Test
    void unsupportedMethodIs405WithAllowHeader() throws Exception {
        ResultActions result = mvc.perform(delete("/probe"));

        expectError(result, 405, "Method Not Allowed");
        result.andExpect(header().string("Allow", containsString("GET")));
    }

    @Test
    void unsupportedMediaTypeIs415() throws Exception {
        expectError(mvc.perform(post("/body").contentType(MediaType.TEXT_PLAIN).content("hi")),
                415, "Unsupported Media Type");
    }

    @Test
    void errorBodyIsJsonEvenWhenTheClientDoesNotAcceptJson() throws Exception {
        probe.failure = new ConflictException("Room is full");

        expectError(mvc.perform(get("/probe").accept(MediaType.TEXT_HTML)), 409, "Conflict");
    }
}
