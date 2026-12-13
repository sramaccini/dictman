package com.logicwarez.dictman.autoconfigure;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.SmartLifecycle;

import com.logicwarez.dictman.support.CacheInvalidator;

/**
 * Runs {@link CacheInvalidator#checkRevisions()} every {@code dictman.cache.revision-check} on a daemon thread of its
 * own, so it does not depend on the application's scheduling. Off with a zero interval.
 */
public class RevisionCheckScheduler implements SmartLifecycle {

    private static final Log log = LogFactory.getLog(RevisionCheckScheduler.class);

    private final CacheInvalidator invalidator;
    private final Duration interval;
    private ScheduledExecutorService executor;

    public RevisionCheckScheduler(CacheInvalidator invalidator, Duration interval) {
        this.invalidator = invalidator;
        this.interval = interval;
    }

    @Override
    public synchronized void start() {
        if (interval == null || interval.isZero() || interval.isNegative() || executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "dictman-revision-check");
            thread.setDaemon(true);
            return thread;
        });
        long millis = interval.toMillis();
        executor.scheduleWithFixedDelay(this::check, millis, millis, TimeUnit.MILLISECONDS);
    }

    private void check() {
        try {
            invalidator.checkRevisions();
        } catch (RuntimeException e) {
            log.warn("dictman: revision check failed: " + e);
        }
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
