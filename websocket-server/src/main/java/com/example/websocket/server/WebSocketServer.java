package com.example.websocket.server;

import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.eclipse.jetty.websocket.api.Callback;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler;

import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Embedded Jetty 12 Core WebSocket server for a local JSON round-trip experiment.
 * Jetty owns TCP connections, HTTP upgrades, WebSocket framing and worker threads.
 * This wrapper owns configuration, lifecycle and delivery of complete text messages.
 * No Servlet, Jakarta EE, Spring or JSON API is required by this code.
 * The demo has no TLS or authentication and must remain a controlled local test.
 */
public final class WebSocketServer implements AutoCloseable {
    private static final int MAX_MESSAGE = 1024 * 1024;
    private final Server server = new Server();
    private final ServerConnector connector = new ServerConnector(server);

    /**
     * Configures but does not start an independent Jetty server.
     * @param port local TCP port (use an available, approved port)
     * @param messageHandler callback invoked before echoing each text message
     */
    public WebSocketServer(int port, Consumer<String> messageHandler) {
        Objects.requireNonNull(messageHandler, "messageHandler");

        // Bind only to IPv4 loopback, not every network interface.
        connector.setHost("127.0.0.1");
        connector.setPort(port);
        server.addConnector(connector);

        // The root HTTP context contains the WebSocket upgrade handler.
        // Jetty turns an HTTP Upgrade request into a WebSocket session.
        ContextHandler context = new ContextHandler("/");
        server.setHandler(context);
        context.setHandler(WebSocketUpgradeHandler.from(server, context, container -> {
            container.setMaxTextMessageSize(MAX_MESSAGE);
            container.setMaxBinaryMessageSize(MAX_MESSAGE);
            container.setIdleTimeout(Duration.ofMinutes(5));

            // Create a distinct endpoint for each connection, not a shared Session.
            // The regex restricts the WebSocket endpoint to the root path.
            container.addMapping("regex|^/$", (request, response, callback) ->
                    new JsonEndpoint(messageHandler));
        }));
    }

    /** Starts Jetty and returns after it has bound the listener. */
    public void start() throws Exception {
        server.start();
        System.out.println("Listening on /127.0.0.1:" + connector.getLocalPort());
    }

    /** Stops the independent Jetty server and releases its resources. */
    public void stop() throws Exception {
        server.stop();
    }

    @Override
    public void close() throws Exception {
        stop();
    }

    /**
     * A per-connection endpoint. Jetty invokes these methods when events occur.
     * The explicit demand mechanism serializes messages and outstanding echo writes.
     */
    public static final class JsonEndpoint implements Session.Listener {
        private final Consumer<String> messageHandler;
        private Session session;

        public JsonEndpoint(Consumer<String> messageHandler) {
            this.messageHandler = messageHandler;
        }

        @Override
        public void onWebSocketOpen(Session session) {
            this.session = session;
            System.out.println("WebSocket connected");
            // Tell Jetty that this endpoint is ready for its next incoming event.
            session.demand();
        }

        @Override
        public void onWebSocketText(String message) {
            // Jetty has already validated, unmasked and assembled the text message.
            // Treat JSON as opaque text: this is not a JSON parser.
            try {
                messageHandler.accept(message);
            } catch (RuntimeException failure) {
                fail(failure);
                return;
            }

            // sendText is asynchronous. Demand another event only once this echo
            // has been sent, so two writes do not overlap on this session.
            session.sendText(message, Callback.from(session::demand, this::fail));
        }

        @Override
        public void onWebSocketBinary(ByteBuffer payload, Callback callback) {
            // This POC accepts text only. Release Jetty's buffer before closing.
            callback.succeed();
            session.close(1003, "Text messages only", Callback.NOOP);
        }

        private void fail(Throwable failure) {
            failure.printStackTrace();
            session.close(1011, "Message processing failed", Callback.NOOP);
        }

        @Override
        public void onWebSocketClose(int statusCode, String reason) {
            System.out.println("WebSocket disconnected: " + statusCode);
        }

        @Override
        public void onWebSocketError(Throwable failure) {
            failure.printStackTrace();
        }
    }

    /** Standalone demo; a host application can instead manage start() and stop(). */
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 18766;
        Path output = Path.of(args.length > 1 ? args[1] : "received.json");
        // Jetty can serve multiple sessions. Serialize writes to this one demo file.
        Object fileLock = new Object();
        try (WebSocketServer demo = new WebSocketServer(port, json -> {
            synchronized (fileLock) {
                try {
                    Files.writeString(output, json, StandardCharsets.UTF_8);
                    System.out.println("Saved JSON to " + output.toAbsolutePath());
                } catch (java.io.IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        })) {
            // Jetty registers its own shutdown hook when this flag is enabled.
            demo.server.setStopAtShutdown(true);
            demo.start();
            // Keep the demonstration alive. A host would not call join() on its UI thread.
            demo.server.join();
        }
    }
}
