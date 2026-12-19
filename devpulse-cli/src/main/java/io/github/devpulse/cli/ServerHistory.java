package io.github.devpulse.cli;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.http.ErrorEnvelope;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.state.ServerState;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.JacksonException;

final class ServerHistory {
    private final Path workspace;
    private final int port;
    private final HttpClient client = HttpClient.newHttpClient();

    ServerHistory(Path directory, Integer port) throws IOException {
        workspace = directory == null ? null : directory.toRealPath();
        this.port =
                port == null
                        ? ServerState.read(ServerPaths.defaults().state())
                                .orElseThrow(() ->
                                        new IOException("Server not running; start it first."))
                                .port()
                        : port;
        if (this.port < 1 || this.port > 65535) {
            throw new IOException("Invalid server port.");
        }
    }

    List<RunHistory.Observation> list() throws IOException, InterruptedException {
        if (workspace != null) {
            return query(false);
        }
        return request("/api/runs", RunResource.RunList.class).runs().stream()
                .map(item -> {
                    var run = item.run();
                    return new RunHistory.Observation(
                            new RunHistory.Snapshot(
                                    run.id(),
                                    run.target(),
                                    item.workspace(),
                                    run.parallelism(),
                                    run.workerPid() == null ? 0 : run.workerPid(),
                                    run.workerStartedAt(),
                                    run.startedAt(),
                                    run.finishedAt(),
                                    RunHistory.State.valueOf(run.state()),
                                    List.of()),
                            null);
                })
                .toList();
    }

    Optional<RunHistory.Observation> latest() throws IOException, InterruptedException {
        return query(true).stream().findFirst();
    }

    RunHistory.Observation get(String id) throws IOException, InterruptedException {
        validateId(id);
        var result = request("/api/runs/" + id, RunHistory.Observation.class);
        if (workspace != null && !workspace.toString().equals(result.snapshot().workspace())) {
            throw new RequestFailure("TARGET_INVALID", "Run not found: " + id);
        }
        return result;
    }

    Map<String, List<DaemonManager.Instance>> daemons(String id)
            throws IOException, InterruptedException {
        validateId(id);
        return request("/api/runs/" + id + "/daemons", RunResource.Daemons.class).tasks();
    }

    java.io.InputStream log(String id, String task) throws IOException, InterruptedException {
        validateId(id);
        var encoded = URLEncoder.encode(task, StandardCharsets.UTF_8).replace("+", "%20");
        var request =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/runs/"
                                                + id
                                                + "/logs/"
                                                + encoded
                                                + "/stream"))
                        .header("X-Devpulse-Client", "devpulse-cli")
                        .GET()
                        .build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() == 204) {
            response.body().close();
            return null;
        }
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Server log request failed (" + response.statusCode() + ").");
        }
        return response.body();
    }

    RunResource.StopResult stop(String id, String task, String instance)
            throws IOException, InterruptedException {
        validateId(id);
        return request(
                "/api/runs/" + id + "/daemons/stop",
                RunResource.StopResult.class,
                Json.toJson(new RunResource.StopDaemons(task, instance)));
    }

    String submit(Path workflow, Integer jobs) throws IOException, InterruptedException {
        return submit(workflow, jobs, java.util.List.of(), java.util.List.of());
    }

    String submit(
            Path workflow,
            Integer jobs,
            java.util.List<String> tags,
            java.util.List<String> skipTags)
            throws IOException, InterruptedException {
        var body =
                Json.toJson(
                        new RunResource.Submit(
                                workspace.toString(),
                                workflow.toAbsolutePath().normalize().toString(),
                                jobs,
                                null,
                                tags,
                                skipTags));
        var response = send("/api/runs", body);
        requireStatus(response, 202);
        return runId(response);
    }

    void cancel(String id) throws IOException, InterruptedException {
        validateId(id);
        requireStatus(send("/api/runs/" + id + "/cancel", ""), 202);
    }

    RetryPlan retryPlan(String id, boolean fromScratch, Integer jobs)
            throws IOException, InterruptedException {
        validateId(id);
        return request(
                "/api/runs/" + id + "/retry",
                RetryPlan.class,
                Json.toJson(new RetryRequest(true, fromScratch, jobs)));
    }

    String retry(String id, boolean fromScratch, Integer jobs)
            throws IOException, InterruptedException {
        validateId(id);
        var response =
                send(
                        "/api/runs/" + id + "/retry",
                        Json.toJson(new RetryRequest(false, fromScratch, jobs)));
        requireStatus(response, 202);
        return runId(response);
    }

    private static String runId(HttpResponse<String> response) throws IOException {
        var submitted = parse(response.body(), RunResource.Submitted.class);
        validateId(submitted.runId());
        return submitted.runId();
    }

    static String runIdJson(String id) {
        return Json.toJson(new RunResource.Submitted(id));
    }

    record RetryRequest(boolean dryRun, boolean fromScratch, Integer jobs) {}

    record RetryPlan(List<String> rerun, List<String> reuse, Map<String, String> reasons) {}

    RunResource.ConsoleChunk console(String id, long offset)
            throws IOException, InterruptedException {
        validateId(id);
        return request(
                "/api/runs/" + id + "/console?offset=" + offset, RunResource.ConsoleChunk.class);
    }

    Optional<RunResource.Completion> completion(String id)
            throws IOException, InterruptedException {
        validateId(id);
        var response = send("/api/runs/" + id + "/completion", null);
        if (response.statusCode() == 202) {
            return Optional.empty();
        }
        requireStatus(response, 200);
        return Optional.of(parse(response.body(), RunResource.Completion.class));
    }

    private List<RunHistory.Observation> query(boolean latest)
            throws IOException, InterruptedException {
        var directory = URLEncoder.encode(workspace.toString(), StandardCharsets.UTF_8);
        return request(
                        "/api/runs/history?directory=" + directory + "&latest=" + latest,
                        RunResource.History.class)
                .runs();
    }

    private <T> T request(String path, Class<T> type) throws IOException, InterruptedException {
        return request(path, type, null);
    }

    private <T> T request(String path, Class<T> type, String body)
            throws IOException, InterruptedException {
        var response = send(path, body);
        requireStatus(response, 200);
        return parse(response.body(), type);
    }

    private HttpResponse<String> send(String path, String body)
            throws IOException, InterruptedException {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .timeout(Duration.ofSeconds(30))
                        .header("X-Devpulse-Client", "devpulse-cli");
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        try {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (java.net.ConnectException exception) {
            throw new IOException("Server not running; start it first.", exception);
        }
    }

    private static void requireStatus(HttpResponse<String> response, int status)
            throws IOException {
        if (response.statusCode() != status) {
            try {
                var error = Json.fromJson(response.body(), ErrorEnvelope.class);
                if (error != null && error.error() != null && error.error().message() != null) {
                    throw new RequestFailure(error.error().code(), error.error().message());
                }
            } catch (IllegalArgumentException | JacksonException exception) {
                throw new IOException(
                        "Invalid error response from server (" + response.statusCode() + ").",
                        exception);
            }
            throw new IOException("Server request failed (" + response.statusCode() + ").");
        }
    }

    private static <T> T parse(String body, Class<T> type) throws IOException {
        try {
            var value = Json.fromJson(body, type);
            if (value == null) {
                throw new IOException("Server returned an empty response.");
            }
            return value;
        } catch (IllegalArgumentException | JacksonException exception) {
            throw new IOException("Invalid server response.", exception);
        }
    }

    private static void validateId(String id) throws IOException {
        try {
            if (id == null || !UUID.fromString(id).toString().equals(id)) {
                throw new IllegalArgumentException("Invalid UUID");
            }
        } catch (IllegalArgumentException exception) {
            throw new RequestFailure("TARGET_INVALID", "Invalid run ID: " + id);
        }
    }

    static String errorCode(IOException exception) {
        return exception instanceof RequestFailure failure ? failure.code() : "INFRASTRUCTURE";
    }

    static final class RequestFailure extends IOException {
        private final String code;

        RequestFailure(String code, String message) {
            super(message);
            this.code = code;
        }

        String code() {
            return code;
        }
    }
}
