package insilico.padel.api;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Closes the service after a period without requests.
 * <p>
 * Every completed request resets the timer ({@link #requestFinished()}). A request still running is never
 * interrupted: the service is closed only when no request is in progress and the last one finished more than the
 * configured time ago. The check runs on a daemon thread every 30 seconds (more often for very short timeouts).
 */
public final class IdleWatchdog {

    private static final Logger LOG = Logger.getLogger(IdleWatchdog.class.getName());

    private final long idleNanos;
    private final Runnable onIdle;
    private final AtomicLong lastActivity = new AtomicLong(System.nanoTime());
    private final AtomicInteger activeRequests = new AtomicInteger();
    private final ScheduledExecutorService scheduler;

    /**
     * @param idleMillis time without requests after which the service closes; must be positive
     * @param onIdle action that stops the service, run once on the watchdog thread
     */
    public IdleWatchdog(long idleMillis, Runnable onIdle) {
        if (idleMillis <= 0)
            throw new IllegalArgumentException("Idle time must be positive");
        this.idleNanos = TimeUnit.MILLISECONDS.toNanos(idleMillis);
        this.onIdle = onIdle;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "padel-idle-watchdog");
            t.setDaemon(true);
            return t;
        });
        long periodMillis = Math.max(1000, Math.min(30_000, idleMillis / 4));
        scheduler.scheduleAtFixedRate(this::check, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
    }

    /** To be called when a request starts being processed. */
    public void requestStarted() {
        activeRequests.incrementAndGet();
    }

    /** To be called when a request has been answered (successfully or not): resets the idle timer. */
    public void requestFinished() {
        lastActivity.set(System.nanoTime());
        activeRequests.decrementAndGet();
    }

    private void check() {
        if (activeRequests.get() > 0)
            return;
        long idle = System.nanoTime() - lastActivity.get();
        if (idle >= idleNanos) {
            LOG.info(String.format("No requests for %d s: closing the service", TimeUnit.NANOSECONDS.toSeconds(idle)));
            scheduler.shutdown();
            onIdle.run();
        }
    }

    /** Stops the watchdog without running the idle action. */
    public void stop() {
        scheduler.shutdownNow();
    }
}
