package insilico.padel;

import insilico.padel.api.padelAPI;

import java.io.IOException;
import java.net.BindException;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Entry point of the PaDEL service.
 * <pre>
 * java -jar PadelService-x.y.z.jar --port N --idle-minutes N [--host H]
 * </pre>
 * <ul>
 *     <li>{@code --port}: port to listen on, chosen by the client (required);</li>
 *     <li>{@code --idle-minutes}: minutes without requests after which the service closes itself; 0 to never close,
 *     e.g. when its lifecycle is managed by a container (required);</li>
 *     <li>{@code --host}: address to bind, default {@code 127.0.0.1}; use {@code 0.0.0.0} inside a container.</li>
 * </ul>
 * Once listening it prints {@value #READY_PREFIX} followed by the port on standard output, so the client can wait
 * for that line. Log messages go to standard error.
 * <p>
 * Exit codes: {@value #EXIT_OK} normal end (idle timeout or {@code /shutdown}), {@value #EXIT_BAD_ARGS} invalid
 * arguments, {@value #EXIT_PORT_IN_USE} port already in use (the client should retry with another port),
 * {@value #EXIT_STARTUP_ERROR} any other startup failure.
 */
public final class PadelServiceMain {

    public static final String READY_PREFIX = "PADEL-SERVICE READY port=";

    public static final int EXIT_OK = 0;
    public static final int EXIT_BAD_ARGS = 2;
    public static final int EXIT_PORT_IN_USE = 3;
    public static final int EXIT_STARTUP_ERROR = 4;

    private static final Logger LOG = Logger.getLogger(PadelServiceMain.class.getName());

    private PadelServiceMain() { }

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "true");
        configureLogging();

        Integer port = null;
        Integer idleMinutes = null;
        String host = "127.0.0.1";
        try {
            for (int i = 0; i < args.length; i++) {
                String value = i + 1 < args.length ? args[i + 1] : null;
                switch (args[i]) {
                    case "--port" -> { port = Integer.parseInt(require(args[i], value)); i++; }
                    case "--idle-minutes" -> { idleMinutes = Integer.parseInt(require(args[i], value)); i++; }
                    case "--host" -> { host = require(args[i], value); i++; }
                    default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
                }
            }
            if (port == null || idleMinutes == null)
                throw new IllegalArgumentException("--port and --idle-minutes are required");
            if (port < 1 || port > 65535)
                throw new IllegalArgumentException("Invalid port: " + port);
            if (idleMinutes < 0)
                throw new IllegalArgumentException("Invalid idle minutes: " + idleMinutes);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("Usage: java -jar PadelService.jar --port N --idle-minutes N [--host H]");
            System.exit(EXIT_BAD_ARGS);
            return;
        }

        String version = PadelServiceMain.class.getPackage().getImplementationVersion();
        if (version == null)
            version = "dev";

        padelAPI api;
        try {
            api = new padelAPI(host, port, version, () -> System.exit(EXIT_OK));
        } catch (BindException e) {
            LOG.severe("Port " + port + " already in use on " + host + ": " + e.getMessage());
            System.exit(EXIT_PORT_IN_USE);
            return;
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.SEVERE, "Unable to start the service", e);
            System.exit(EXIT_STARTUP_ERROR);
            return;
        }

        api.start(idleMinutes * 60_000L);
        LOG.info(String.format("PaDEL service %s listening on %s:%d, idle timeout %s", version, host, api.getPort(),
                idleMinutes == 0 ? "disabled" : idleMinutes + " min"));
        System.out.println(READY_PREFIX + api.getPort());
        System.out.flush();
    }

    private static String require(String option, String value) {
        if (value == null)
            throw new IllegalArgumentException(option + " needs a value");
        return value;
    }

    /** One-line log records on standard error. */
    private static void configureLogging() {
        System.setProperty("java.util.logging.SimpleFormatter.format", "%1$tF %1$tT %4$s %2$s - %5$s%6$s%n");
        Logger root = Logger.getLogger("");
        for (var h : root.getHandlers())
            root.removeHandler(h);
        ConsoleHandler handler = new ConsoleHandler();
        handler.setFormatter(new SimpleFormatter());
        handler.setLevel(Level.INFO);
        root.addHandler(handler);
    }
}
