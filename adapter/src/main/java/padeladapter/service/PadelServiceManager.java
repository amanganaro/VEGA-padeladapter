package padeladapter.service;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import padeladapter.dto.PadelRequest;
import padeladapter.dto.PadelResponse;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Starts, calls and stops the PaDEL service process. One service per JVM, shared by all the callers.
 * <p>
 * The service is started on the first request: the adapter picks a free port and passes it, together with the idle
 * timeout, on the command line; it then waits for the {@value #READY_PREFIX} line. If the service closed itself
 * after the idle timeout (or died), the next request starts it again. A request that takes longer than the request
 * timeout kills the process; the following request starts a new one. At JVM exit the service is asked to shut down.
 * <p>
 * Settings (system properties): {@value #IDLE_PROPERTY} (minutes, default {@value #DEFAULT_IDLE_MINUTES}),
 * {@value #TIMEOUT_PROPERTY} (seconds, default {@value #DEFAULT_TIMEOUT_SECONDS}), plus the jar and folder
 * properties of {@link LocalJar}.
 * <p>
 * Requests are sent one at a time: the service is single-threaded anyway.
 */
public final class PadelServiceManager {

    private static final Logger LOG = Logger.getLogger(PadelServiceManager.class.getName());

    static final String IDLE_PROPERTY = "vega.padel.idle.minutes";
    static final String TIMEOUT_PROPERTY = "vega.padel.request.timeout.seconds";
    static final int DEFAULT_IDLE_MINUTES = 15;
    static final int DEFAULT_TIMEOUT_SECONDS = 120;

    /** Must match {@code insilico.padel.PadelServiceMain.READY_PREFIX}. */
    static final String READY_PREFIX = "PADEL-SERVICE READY port=";
    /** Must match {@code insilico.padel.PadelServiceMain.EXIT_PORT_IN_USE}. */
    static final int EXIT_PORT_IN_USE = 3;

    private static final int START_ATTEMPTS = 5;
    private static final int READY_TIMEOUT_SECONDS = 60;
    private static final String LOG_FILE = "padel-service.log";

    private static final PadelServiceManager INSTANCE = new PadelServiceManager();

    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private Process process;
    private int port;
    private boolean shutdownHookAdded = false;

    private PadelServiceManager() { }

    public static PadelServiceManager getInstance() {
        return INSTANCE;
    }

    /**
     * Sends one request to the service, starting it if needed.
     *
     * @param request the molecule and its blocks
     * @return the service answer (it may carry {@code Error=true} for a molecule that cannot be processed)
     * @throws Exception if the service cannot be started or does not answer properly
     */
    public synchronized PadelResponse calculate(PadelRequest request) throws Exception {
        String body = gson.toJson(request);
        ensureStarted();
        try {
            return post(body);
        } catch (ConnectException e) {
            // The service closed itself (idle timeout) or died between the check and the call: start it again once
            LOG.info("PaDEL service not reachable, restarting it");
            stopProcess();
            ensureStarted();
            return post(body);
        }
    }

    /** Port of the running service, or -1 if it is not running. For tests and diagnostics. */
    public synchronized int getPort() {
        return isRunning() ? port : -1;
    }

    /** The service process, or null if it is not running. For tests and diagnostics. */
    public synchronized Process getProcess() {
        return isRunning() ? process : null;
    }

    /** Asks the service to shut down and waits for it; does nothing if it is not running. */
    public synchronized void shutdown() {
        if (!isRunning())
            return;
        try {
            HttpRequest req = HttpRequest.newBuilder(uri("/shutdown"))
                    .timeout(Duration.ofSeconds(1))
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            http.send(req, HttpResponse.BodyHandlers.discarding());
            process.waitFor(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOG.log(Level.FINE, "Shutdown request failed", e);
        }
        stopProcess();
    }

    private PadelResponse post(String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(uri("/calculate"))
                .timeout(Duration.ofSeconds(intProperty(TIMEOUT_PROPERTY, DEFAULT_TIMEOUT_SECONDS)))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            // The calculation is stuck: kill the process, the next request will start a fresh one
            LOG.warning("PaDEL service did not answer in time: killing it");
            stopProcess();
            throw new Exception("PaDEL service timeout after " + intProperty(TIMEOUT_PROPERTY, DEFAULT_TIMEOUT_SECONDS)
                    + " s");
        }
        PadelResponse parsed;
        try {
            parsed = gson.fromJson(res.body(), PadelResponse.class);
        } catch (JsonParseException e) {
            throw new Exception("Invalid answer from the PaDEL service (HTTP " + res.statusCode() + "): " + res.body());
        }
        if (parsed == null)
            throw new Exception("Empty answer from the PaDEL service (HTTP " + res.statusCode() + ")");
        if (res.statusCode() != 200)
            throw new Exception("PaDEL service error (HTTP " + res.statusCode() + "): " + parsed.ErrorMessage);
        return parsed;
    }

    private boolean isRunning() {
        return process != null && process.isAlive();
    }

    private void ensureStarted() throws Exception {
        if (isRunning())
            return;
        stopProcess();

        Path folder = LocalJar.defaultFolder();
        Path jar = LocalJar.ensure(folder);
        Files.createDirectories(folder);
        Path log = folder.resolve(LOG_FILE);
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        int idle = intProperty(IDLE_PROPERTY, DEFAULT_IDLE_MINUTES);

        for (int attempt = 1; attempt <= START_ATTEMPTS; attempt++) {
            int candidate = freePort();
            ProcessBuilder pb = new ProcessBuilder(java, "-jar", jar.toString(),
                    "--port", String.valueOf(candidate), "--idle-minutes", String.valueOf(idle));
            pb.redirectError(ProcessBuilder.Redirect.appendTo(log.toFile()));
            Process p = pb.start();

            Integer readyPort = waitForReady(p);
            if (readyPort != null) {
                process = p;
                port = readyPort;
                addShutdownHook();
                LOG.info("PaDEL service started on port " + port + " (" + jar + ")");
                return;
            }
            if (!p.isAlive() && p.exitValue() == EXIT_PORT_IN_USE) {
                LOG.info("Port " + candidate + " taken in the meantime, retrying with another one");
                continue;
            }
            p.destroyForcibly();
            throw new Exception("Unable to start the PaDEL service" + (p.isAlive() ? " (no answer in "
                    + READY_TIMEOUT_SECONDS + " s)" : " (exit code " + p.exitValue() + ")") + ". Last log lines:\n"
                    + tail(log, 15));
        }
        throw new Exception("Unable to start the PaDEL service: no free port after " + START_ATTEMPTS + " attempts");
    }

    /**
     * Reads the standard output of the process until the READY line, then keeps draining it on a daemon thread.
     *
     * @return the port announced by the service, or null if it exited or did not get ready in time
     */
    private static Integer waitForReady(Process p) throws InterruptedException {
        CompletableFuture<Integer> ready = new CompletableFuture<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!ready.isDone() && line.startsWith(READY_PREFIX)) {
                        try {
                            ready.complete(Integer.parseInt(line.substring(READY_PREFIX.length()).trim()));
                        } catch (NumberFormatException e) {
                            ready.complete(null);
                        }
                    }
                }
            } catch (IOException ignored) {
                // process gone
            }
            ready.complete(null);
        }, "padel-service-stdout");
        reader.setDaemon(true);
        reader.start();
        try {
            return ready.get(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            return null;
        } finally {
            if (!ready.isDone())
                ready.complete(null);
            // Give a process that is exiting the time to report its exit code
            if (!p.isAlive() || ready.getNow(null) == null)
                p.waitFor(2, TimeUnit.SECONDS);
        }
    }

    private void stopProcess() {
        if (process != null) {
            process.destroyForcibly();
            try {
                process.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        process = null;
        port = -1;
    }

    private void addShutdownHook() {
        if (shutdownHookAdded)
            return;
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "padel-service-shutdown"));
        shutdownHookAdded = true;
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            s.setReuseAddress(true);
            return s.getLocalPort();
        }
    }

    private static int intProperty(String name, int def) {
        try {
            return Integer.parseInt(System.getProperty(name, String.valueOf(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String tail(Path file, int lines) {
        try {
            List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            return String.join("\n", new ArrayList<>(all.subList(Math.max(0, all.size() - lines), all.size())));
        } catch (IOException e) {
            return "(log not readable: " + e.getMessage() + ")";
        }
    }
}
