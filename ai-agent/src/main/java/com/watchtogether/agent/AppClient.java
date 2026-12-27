package com.watchtogether.agent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Drives WatchTogether through its public HTTP API, exactly as a browser would. */
class AppClient {

    record Movie(int id, String title, Integer runtime) {
    }

    record Result(Movie movie, String verdict, int likes, int passes) {
    }

    record RoomView(List<Movie> deck, List<Result> results) {
    }

    record Membership(String code, String memberToken) {
    }

    static class UnexpectedStatus extends RuntimeException {

        private final int status;

        UnexpectedStatus(String request, int expected, HttpResponse<String> response) {
            super("%s answered %d instead of %d: %s".formatted(
                    request, response.statusCode(), expected, response.body()));
            this.status = response.statusCode();
        }

        int status() {
            return status;
        }
    }

    private final JsonMapper mapper = new JsonMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private final URI baseUrl;

    AppClient(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    Membership createRoom(String nickname) {
        return mapper.readValue(call("POST", "/api/rooms", null,
                Map.of("name", "AI agent room", "nickname", nickname), 201), Membership.class);
    }

    Membership join(String code, String nickname) {
        return mapper.readValue(call("POST", "/api/rooms/" + code + "/members", null,
                Map.of("nickname", nickname), 201), Membership.class);
    }

    RoomView view(Membership member) {
        return mapper.readValue(call("GET", room(member), member, null, 200), RoomView.class);
    }

    void vote(Membership member, int movieId, boolean liked, int expectedStatus) {
        call("PUT", room(member) + "/votes/" + movieId, member, Map.of("liked", liked), expectedStatus);
    }

    void undo(Membership member, int movieId, int expectedStatus) {
        call("DELETE", room(member) + "/votes/" + movieId, member, null, expectedStatus);
    }

    void markWatched(Membership member, int movieId) {
        call("PUT", room(member) + "/watched/" + movieId, member, null, 204);
    }

    void limitRuntime(Membership member, int minutes, int expectedStatus) {
        call("PUT", room(member) + "/filters", member, Map.of("maxRuntime", minutes), expectedStatus);
    }

    private static String room(Membership member) {
        return "/api/rooms/" + member.code();
    }

    private String call(String method, String path, Membership member, Object body, int expectedStatus) {
        HttpRequest.Builder request = HttpRequest.newBuilder(baseUrl.resolve(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        if (member != null) {
            request.header("X-Member-Token", member.memberToken());
        }
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != expectedStatus) {
                throw new UnexpectedStatus(method + " " + path, expectedStatus, response);
            }
            return response.body();
        } catch (IOException e) {
            throw new AgentException("Cannot reach the application at " + baseUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentException("Interrupted", e);
        }
    }
}
