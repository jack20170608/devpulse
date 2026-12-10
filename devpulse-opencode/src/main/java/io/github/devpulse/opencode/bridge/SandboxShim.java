package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs inside the sandbox: file commands in, opencode HTTP/SSE out. */
public final class SandboxShim implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(SandboxShim.class);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final FileBridgeChannel channel;
    private final OpencodeApi api;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong eventSeq = new AtomicLong();
    private volatile String session;
    private volatile Thread follower;

    public SandboxShim(FileBridgeChannel channel, OpencodeApi api) {
        this.channel = channel;
        this.api = api;
    }

    public static void main(String[] args) throws Exception {
        var options = Options.parse(args);
        FileBridgeChannel channel =
                FileBridgeChannel.open(
                        options.root(), options.channel(), FileBridgeChannel.Role.SANDBOX);
        try (SandboxShim shim =
                new SandboxShim(
                        channel, new DirectOpencodeApi(options.url(), options.password()))) {
            shim.run();
        }
    }

    public void run() throws InterruptedException {
        while (running.get()) {
            try {
                FileBridgeChannel.Batch batch = channel.receive();
                for (BridgeEnvelope command : batch.envelopes()) {
                    handle(command);
                }
                channel.commit(batch);
            } catch (IOException exception) {
                LOGGER.warn("bridge read failed: {}", exception.getMessage());
            }
            Thread.sleep(50);
        }
    }

    private void handle(BridgeEnvelope command) {
        try {
            switch (command.kind()) {
                case "session.create" -> createSession(command);
                case "prompt" -> prompt(command);
                case "interrupt" -> api.interrupt(session);
                case "permission.reply" -> replyPermission(command);
                case "ping" -> event("pong", command.data());
                default -> event("bridge.error", "unknown command " + command.kind());
            }
        } catch (Exception exception) {
            LOGGER.warn("command {} failed: {}", command.kind(), exception.getMessage());
            event(
                    "bridge.error",
                    MAPPER.createObjectNode()
                            .put("command", command.kind())
                            .put("message", exception.getMessage()));
        }
    }

    private void createSession(BridgeEnvelope command) throws Exception {
        String directory = command.data().path("directory").asText(null);
        String title = command.data().path("title").asText(null);
        var created = api.createSession(title, directory);
        session = created.id();
        event(
                "session.created",
                MAPPER.createObjectNode()
                        .put("sessionId", created.id())
                        .put("title", created.title()));
        startFollower();
    }

    private void prompt(BridgeEnvelope command) throws Exception {
        requireSession();
        String text = command.data().path("text").asText("");
        String delivery = command.data().path("delivery").asText(null);
        List<String> files = new java.util.ArrayList<>();
        for (JsonNode file : command.data().path("files")) {
            files.add(file.asText());
        }
        api.prompt(session, text, files, delivery);
    }

    private void replyPermission(BridgeEnvelope command) throws Exception {
        requireSession();
        api.replyPermission(
                session,
                command.data().path("requestID").asText(""),
                command.data().path("decision").asText(""),
                command.data().path("message").asText(null));
        event(
                "permission.result",
                MAPPER.createObjectNode()
                        .put("requestID", command.data().path("requestID").asText(""))
                        .put("status", "ok"));
    }

    private synchronized void startFollower() {
        if (follower != null && follower.isAlive()) {
            return;
        }
        follower =
                Thread.ofVirtual()
                        .name("opencode-sse-" + channel.channel())
                        .start(this::followLoop);
    }

    private void followLoop() {
        while (running.get() && session != null) {
            try {
                api.follow(session, 0, this::forwardEvent, running::get);
            } catch (Exception exception) {
                LOGGER.warn("opencode event stream ended: {}", exception.getMessage());
            }
            if (!running.get()) {
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void forwardEvent(OpencodeApi.SseEvent sse) {
        try {
            JsonNode data =
                    sse.data().isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(sse.data());
            event("opencode.event", data);
        } catch (Exception exception) {
            LOGGER.warn("could not forward opencode event: {}", exception.getMessage());
        }
    }

    private void event(String kind, Object data) {
        try {
            JsonNode payload = data instanceof JsonNode node ? node : MAPPER.valueToTree(data);
            channel.send(
                    BridgeEnvelope.event(
                            "evt-" + eventSeq.incrementAndGet(),
                            kind,
                            channel.channel(),
                            session,
                            eventSeq.get(),
                            payload));
        } catch (IOException exception) {
            LOGGER.warn("could not write bridge event: {}", exception.getMessage());
        }
    }

    private void requireSession() {
        if (session == null || session.isBlank()) {
            throw new IllegalStateException("create a session first");
        }
    }

    @Override
    public void close() throws Exception {
        running.set(false);
        if (follower != null) {
            follower.interrupt();
            follower.join(1000);
        }
        channel.close();
    }

    record Options(Path root, String channel, URI url, String password) {
        static Options parse(String[] args) {
            Path root = null;
            String channel = null;
            URI url = URI.create("http://127.0.0.1:4096");
            String password = System.getenv("OPENCODE_PASSWORD");
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--root" -> root = Path.of(args[++i]);
                    case "--channel" -> channel = args[++i];
                    case "--opencode-url" -> url = URI.create(args[++i]);
                    case "--password" -> password = args[++i];
                    default -> throw new IllegalArgumentException("unknown option " + args[i]);
                }
            }
            if (root == null || channel == null || password == null) {
                throw new IllegalArgumentException(
                        "usage: --root <dir> --channel <id> [--opencode-url <url>]"
                                + " [--password <secret>]");
            }
            return new Options(root, channel, url, password);
        }
    }
}
