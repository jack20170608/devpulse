package io.github.devpulse.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.state.ServerState;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** Drive opencode sessions through the running devpulse server. */
@Command(
        name = "opencode",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Inspect and drive the opencode bridge.",
        subcommands = {
            OpencodeCommand.Status.class,
            OpencodeCommand.Sessions.class,
            OpencodeCommand.Create.class,
            OpencodeCommand.Prompt.class,
            OpencodeCommand.Events.class,
            OpencodeCommand.Interrupt.class,
            OpencodeCommand.Permissions.class,
            OpencodeCommand.Approve.class,
            OpencodeCommand.Mode.class,
            OpencodeCommand.Sandbox.class
        })
public final class OpencodeCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    static String request(ServerState state, String method, String path, String body)
            throws IOException, InterruptedException {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + state.port() + path))
                        .header("X-Devpulse-Client", "devpulse-cli")
                        .header(SystemResource.BOOT_HEADER, state.bootId())
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(30));
        if ("GET".equals(method)) {
            builder.GET();
        } else if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(
                    method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IOException(
                    "Server returned HTTP " + response.statusCode() + ": " + response.body());
        }
        return response.body();
    }

    static ServerState state() throws IOException {
        return ServerCommand.runningState()
                .orElseThrow(() -> new IOException("devpulse server is not running"));
    }

    static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    static JsonArray array(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    static String text(JsonElement element, String name) {
        var value = element.isJsonObject() ? element.getAsJsonObject().get(name) : null;
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    abstract static class Base implements Callable<Integer> {
        @Spec protected CommandSpec spec;

        @Option(
                names = "--format",
                defaultValue = "text",
                description = "Output format: ${COMPLETION-CANDIDATES}.")
        protected OutputFormat format;

        protected void print(String text) {
            spec.commandLine().getOut().println(text);
        }

        protected void json(String body) {
            print(body);
        }

        protected Integer fail(Exception exception) {
            spec.commandLine().getErr().println("error: " + exception.getMessage());
            return 1;
        }
    }

    @Command(name = "status", mixinStandardHelpOptions = true, description = "Show bridge mode.")
    static final class Status extends Base {
        @Override
        public Integer call() {
            try {
                var body = request(state(), "GET", "/api/opencode/status", null);
                if (format == OutputFormat.json) {
                    json(body);
                } else {
                    var node = object(body);
                    print("mode: " + node.get("mode").getAsString());
                    print("sessions: " + node.get("sessions").getAsInt());
                    print("url: " + node.get("url").getAsString());
                }
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "sessions", mixinStandardHelpOptions = true, description = "List sessions.")
    static final class Sessions extends Base {
        @Override
        public Integer call() {
            try {
                var body = request(state(), "GET", "/api/opencode/sessions", null);
                if (format == OutputFormat.json) {
                    json(body);
                } else {
                    var array = array(body);
                    if (array.isEmpty()) {
                        print("No opencode sessions.");
                    }
                    for (var item : array) {
                        print(
                                text(item, "id")
                                        + "  "
                                        + text(item, "state")
                                        + "  "
                                        + text(item, "title"));
                    }
                }
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "create", mixinStandardHelpOptions = true, description = "Create a session.")
    static final class Create extends Base {
        @Parameters(index = "0", description = "Session title.")
        private String title;

        @Option(names = "--directory", description = "Absolute directory inside the sandbox.")
        private String directory;

        @Option(names = "--channel", description = "Existing bridge channel id.")
        private String channel;

        @Override
        public Integer call() {
            try {
                var body = "{\"title\":" + quote(title);
                if (directory != null) {
                    body += ",\"directory\":" + quote(directory);
                }
                if (channel != null) {
                    body += ",\"channel\":" + quote(channel);
                }
                body += "}";
                var response = request(state(), "POST", "/api/opencode/sessions", body);
                if (format == OutputFormat.json) {
                    json(response);
                } else {
                    var node = object(response);
                    print(node.get("id").getAsString());
                }
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "prompt", mixinStandardHelpOptions = true, description = "Send a prompt.")
    static final class Prompt extends Base {
        @Parameters(index = "0", description = "Session id.")
        private String session;

        @Parameters(index = "1", arity = "1..*", description = "Prompt text.")
        private List<String> words;

        @Option(names = "--file", description = "file: URI attachment; repeatable.")
        private List<String> files = new ArrayList<>();

        @Option(names = "--delivery", description = "steer or queue.")
        private String delivery;

        @Override
        public Integer call() {
            try {
                var body = new StringBuilder("{\"text\":");
                body.append(quote(String.join(" ", words)));
                if (!files.isEmpty()) {
                    body.append(",\"files\":[");
                    for (int i = 0; i < files.size(); i++) {
                        if (i > 0) {
                            body.append(',');
                        }
                        body.append(quote(files.get(i)));
                    }
                    body.append(']');
                }
                if (delivery != null) {
                    body.append(",\"delivery\":").append(quote(delivery));
                }
                body.append('}');
                request(
                        state(),
                        "POST",
                        "/api/opencode/sessions/" + session + "/prompt",
                        body.toString());
                print("queued");
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "events", mixinStandardHelpOptions = true, description = "Read events.")
    static final class Events extends Base {
        @Parameters(index = "0", description = "Session id.")
        private String session;

        @Option(names = "--after", defaultValue = "0", description = "Last seen seq.")
        private long after;

        @Option(names = "--follow", description = "Poll for new events.")
        private boolean follow;

        @Override
        public Integer call() {
            try {
                var state = state();
                do {
                    var body =
                            request(
                                    state,
                                    "GET",
                                    "/api/opencode/sessions/"
                                            + session
                                            + "/events?after="
                                            + after
                                            + "&limit=500",
                                    null);
                    var array = array(body);
                    for (var event : array) {
                        after = Math.max(after, event.getAsJsonObject().get("seq").getAsLong());
                        if (format == OutputFormat.json) {
                            print(event.toString());
                        } else {
                            print(
                                    event.getAsJsonObject().get("seq").getAsLong()
                                            + "  "
                                            + text(event, "kind"));
                        }
                    }
                    if (follow) {
                        Thread.sleep(500);
                    }
                } while (follow);
                return 0;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "interrupt", mixinStandardHelpOptions = true, description = "Interrupt a run.")
    static final class Interrupt extends Base {
        @Parameters(index = "0", description = "Session id.")
        private String session;

        @Override
        public Integer call() {
            try {
                request(state(), "POST", "/api/opencode/sessions/" + session + "/interrupt", "");
                print("interrupted");
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(
            name = "permissions",
            mixinStandardHelpOptions = true,
            description = "Pending approvals.")
    static final class Permissions extends Base {
        @Override
        public Integer call() {
            try {
                var body = request(state(), "GET", "/api/opencode/permissions", null);
                if (format == OutputFormat.json) {
                    json(body);
                } else {
                    var array = array(body);
                    if (array.isEmpty()) {
                        print("No pending permissions.");
                    }
                    for (var item : array) {
                        print(
                                text(item, "requestId")
                                        + "  "
                                        + text(item, "action")
                                        + "  "
                                        + text(item, "resources"));
                    }
                }
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(
            name = "approve",
            mixinStandardHelpOptions = true,
            description = "Reply to permission.")
    static final class Approve extends Base {
        @Parameters(index = "0", description = "Session id.")
        private String session;

        @Parameters(index = "1", description = "Permission request id.")
        private String requestId;

        @Option(
                names = "--decision",
                defaultValue = "once",
                description = "once, always, or reject.")
        private String decision;

        @Option(names = "--message", description = "Reason for the decision.")
        private String message;

        @Override
        public Integer call() {
            try {
                var body = "{\"decision\":" + quote(decision);
                if (message != null) {
                    body += ",\"message\":" + quote(message);
                }
                body += "}";
                request(
                        state(),
                        "POST",
                        "/api/opencode/sessions/"
                                + session
                                + "/permissions/"
                                + requestId
                                + "/reply",
                        body);
                print("replied");
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(name = "mode", mixinStandardHelpOptions = true, description = "Switch transport mode.")
    static final class Mode extends Base {
        @Parameters(index = "0", description = "direct or bridge.")
        private String mode;

        @Override
        public Integer call() {
            try {
                var body = "{\"mode\":" + quote(mode) + "}";
                var response = request(state(), "POST", "/api/opencode/mode", body);
                if (format == OutputFormat.json) {
                    json(response);
                } else {
                    print("mode: " + object(response).get("mode").getAsString());
                }
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    @Command(
            name = "sandbox",
            mixinStandardHelpOptions = true,
            description = "Run the sandbox-side bridge shim.")
    static final class Sandbox extends Base {
        @Option(names = "--root", required = true, description = "Shared bridge root.")
        private String root;

        @Option(names = "--channel", required = true, description = "Bridge channel id.")
        private String channel;

        @Option(
                names = "--opencode-url",
                defaultValue = "http://127.0.0.1:4096",
                description = "Local opencode serve URL.")
        private String url;

        @Option(
                names = "--password",
                description = "opencode password; defaults to $OPENCODE_PASSWORD.")
        private String password;

        @Override
        public Integer call() {
            try {
                var args = new ArrayList<String>();
                args.add("--root");
                args.add(root);
                args.add("--channel");
                args.add(channel);
                args.add("--opencode-url");
                args.add(url);
                if (password != null) {
                    args.add("--password");
                    args.add(password);
                }
                io.github.devpulse.opencode.bridge.SandboxShim.main(args.toArray(String[]::new));
                return 0;
            } catch (Exception exception) {
                return fail(exception);
            }
        }
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
