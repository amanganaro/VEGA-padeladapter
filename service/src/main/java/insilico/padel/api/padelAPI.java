package insilico.padel.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import insilico.padel.engine.padelCalculator;
import insilico.padel.request.padelRequest;
import insilico.padel.response.padelResponse;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * REST API of the PaDEL service, on the JDK's built-in HTTP server.
 * <p>
 * Endpoints:
 * <ul>
 *     <li>{@code POST /calculate}: body {@link padelRequest}, answer {@link padelResponse}. A molecule that cannot
 *     be processed is answered with HTTP 200 and {@code Error=true}; a malformed request with 400; an unexpected
 *     failure with 500 (always with a {@link padelResponse} body).</li>
 *     <li>{@code GET /health}: {@code {"status":"ok","version":"..."}}; does not reset the idle timer.</li>
 *     <li>{@code POST /shutdown}: answers, then closes the service.</li>
 * </ul>
 * Requests are served one at a time on a single thread, since PaDEL and the old CDK are not thread-safe.
 */
public class padelAPI {

    private static final Logger LOG = Logger.getLogger(padelAPI.class.getName());

    /** NaN is a legitimate descriptor value (the callers treat it as a descriptor error), so it is serialized. */
    public static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().create();

    private final HttpServer server;
    private final ExecutorService executor;
    private final padelCalculator calculator = new padelCalculator();
    private final String version;
    private final Runnable onShutdown;
    private IdleWatchdog watchdog;

    /**
     * Creates the server and binds the port; requests are not served until {@link #start()}.
     *
     * @param host address to bind ({@code 127.0.0.1} on a desktop, {@code 0.0.0.0} in a container)
     * @param port port to bind
     * @param version version reported by {@code /health}
     * @param onShutdown action that terminates the process, run after {@code /shutdown} or on idle timeout
     * @throws IOException if the port cannot be bound (e.g. {@link java.net.BindException} when already in use)
     */
    public padelAPI(String host, int port, String version, Runnable onShutdown) throws IOException {
        this.version = version;
        this.onShutdown = onShutdown;
        this.server = HttpServer.create(new InetSocketAddress(host, port), 0);
        this.executor = Executors.newSingleThreadExecutor(r -> new Thread(r, "padel-http"));
        server.setExecutor(executor);
        server.createContext("/calculate", this::handleCalculate);
        server.createContext("/health", this::handleHealth);
        server.createContext("/shutdown", this::handleShutdown);
    }

    /**
     * Starts serving requests.
     *
     * @param idleMillis time without requests after which the service closes itself; 0 or less to never close
     */
    public void start(long idleMillis) {
        if (idleMillis > 0)
            watchdog = new IdleWatchdog(idleMillis, this::shutdown);
        server.start();
    }

    /** Port actually bound. */
    public int getPort() {
        return server.getAddress().getPort();
    }

    /** Stops the server and runs the shutdown action. */
    public void shutdown() {
        if (watchdog != null)
            watchdog.stop();
        server.stop(0);
        executor.shutdown();
        onShutdown.run();
    }

    private void handleCalculate(HttpExchange ex) throws IOException {
        long start = System.nanoTime();
        if (watchdog != null)
            watchdog.requestStarted();
        int status;
        padelResponse res;
        try {
            if (!"POST".equals(ex.getRequestMethod())) {
                status = 405;
                res = errorResponse("Method not allowed: use POST");
            } else {
                padelRequest req = null;
                String parseError = null;
                try (InputStream in = ex.getRequestBody()) {
                    req = GSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), padelRequest.class);
                } catch (JsonParseException e) {
                    parseError = e.getMessage();
                }
                if (req == null) {
                    status = 400;
                    res = errorResponse("Malformed request" + (parseError != null ? ": " + parseError : ""));
                } else {
                    status = 200;
                    res = calculator.Calculate(req);
                }
            }
        } catch (Throwable e) {
            LOG.log(Level.SEVERE, "Unexpected error in /calculate", e);
            status = 500;
            res = errorResponse("Unexpected error: " + e);
        }
        try {
            send(ex, status, GSON.toJson(res));
        } finally {
            if (watchdog != null)
                watchdog.requestFinished();
            LOG.info(String.format("/calculate %d %s %d ms", status, res.Error ? "ERROR " + res.ErrorMessage : "OK",
                    (System.nanoTime() - start) / 1_000_000));
        }
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("version", version);
        send(ex, 200, GSON.toJson(body));
    }

    private void handleShutdown(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) {
            send(ex, 405, GSON.toJson(errorResponse("Method not allowed: use POST")));
            return;
        }
        send(ex, 200, "{\"status\":\"shutting down\"}");
        LOG.info("Shutdown requested");
        // Closed from another thread: stopping the server from its own executor would wait for this very exchange
        Thread t = new Thread(this::shutdown, "padel-shutdown");
        t.start();
    }

    private static padelResponse errorResponse(String message) {
        padelResponse res = new padelResponse();
        res.Error = true;
        res.ErrorMessage = message;
        return res;
    }

    private static void send(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
