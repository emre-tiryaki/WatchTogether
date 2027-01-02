package com.watchtogether.agent;

import com.watchtogether.agent.RoomModel.Choice;
import java.io.IOException;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One logged-in user who drives WatchTogether through its public HTTP API, exactly as a browser would. */
class AppClient {

    record Movie(long id, String title) {
    }

    record Member(String username, int swipes, boolean finished) {
    }

    /** @param result null until the room is finished, and when no movie was chosen */
    record RoomView(String code, String status, String host, List<Member> members, Movie result, boolean unanimous) {
    }

    /** The application answered a request that always has to work with an error. */
    static class UnexpectedStatus extends RuntimeException {

        UnexpectedStatus(String request, HttpResponse<String> response) {
            super("%s answered %d: %s".formatted(request, response.statusCode(), response.body()));
        }
    }

    private final URI baseUrl;
    private final CookieManager cookies = new CookieManager();
    private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
    private final String username = "agent_" + UUID.randomUUID().toString().substring(0, 8);

    private AppClient(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    /** Creates an account with a random name and logs in. */
    static AppClient register(URI baseUrl) {
        AppClient client = new AppClient(baseUrl);
        client.expectSuccess("GET", "/api/auth/csrf", null);
        client.expectSuccess("POST", "/api/auth/register",
                Map.of("username", client.username, "password", UUID.randomUUID().toString()));
        return client;
    }

    String username() {
        return username;
    }

    /** Returns the code of the room. */
    String createRoom() {
        return Json.read(expectSuccess("POST", "/api/rooms", null), RoomView.class).code();
    }

    RoomView view(String room) {
        return Json.read(expectSuccess("GET", path(room), null), RoomView.class);
    }

    Set<Long> deck(String room) {
        return Arrays.stream(Json.read(expectSuccess("GET", path(room) + "/deck", null), Movie[].class))
                .map(Movie::id).collect(Collectors.toSet());
    }

    /** This and the following methods return the HTTP status, because a scenario may expect a refusal. */
    int join(String room) {
        return send("POST", path(room) + "/join", null).statusCode();
    }

    int start(String room) {
        return send("POST", path(room) + "/start", null).statusCode();
    }

    int vote(String room, long movieId, Choice choice) {
        return send("POST", path(room) + "/swipe", Map.of("movieId", movieId, "choice", choice)).statusCode();
    }

    int removeMember(String room, String username) {
        return send("DELETE", path(room) + "/members/" + username, null).statusCode();
    }

    private static String path(String room) {
        return "/api/rooms/" + room;
    }

    private String expectSuccess(String method, String path, Object body) {
        HttpResponse<String> response = send(method, path, body);
        if (response.statusCode() >= 300) {
            throw new UnexpectedStatus(method + " " + path, response);
        }
        return response.body();
    }

    private HttpResponse<String> send(String method, String path, Object body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(baseUrl.resolve(path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue)
                .findFirst().ifPresent(token -> request.header("X-XSRF-TOKEN", token));
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AgentException("Cannot reach the application at " + baseUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentException("Interrupted", e);
        }
    }
}
