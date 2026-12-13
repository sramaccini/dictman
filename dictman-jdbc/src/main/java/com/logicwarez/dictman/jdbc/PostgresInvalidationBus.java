package com.logicwarez.dictman.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import javax.sql.DataSource;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.context.SmartLifecycle;

import com.logicwarez.dictman.spi.Invalidation;
import com.logicwarez.dictman.spi.InvalidationBus;

import tools.jackson.databind.json.JsonMapper;

/**
 * Invalidation between nodes with PostgreSQL {@code LISTEN/NOTIFY} ({@code dictman.cache.invalidation: postgres}):
 * no infrastructure besides the database. One connection per node stays open for {@code LISTEN}; after a
 * disconnection it reconnects, and the revision check covers the messages lost in between.
 *
 * <p>Messages are sent on a connection of their own, not the caller's: they are published after the commit, when
 * the transaction's connection may no longer commit.
 */
public class PostgresInvalidationBus implements InvalidationBus, SmartLifecycle {

    private static final Log log = LogFactory.getLog(PostgresInvalidationBus.class);
    private static final int POLL_MILLIS = 5_000;
    private static final long RECONNECT_MILLIS = 5_000;

    private final DataSource dataSource;
    private final JsonMapper json;
    private final String channel;
    private final List<Consumer<Invalidation>> listeners = new CopyOnWriteArrayList<>();
    private volatile Thread thread;
    private volatile boolean running;

    /**
     * @param channel channel name: {@code dictman_invalidation}, with the schema appended when there is one, so
     *                applications sharing a database with different schemas do not invalidate each other
     */
    public PostgresInvalidationBus(DataSource dataSource, JsonMapper json, String channel) {
        if (!channel.matches("^[a-z_][a-z0-9_]{0,62}$")) {
            throw new IllegalArgumentException("Invalid channel: " + channel);
        }
        this.dataSource = dataSource;
        this.json = json;
        this.channel = channel;
    }

    @Override
    public void publish(Invalidation message) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT pg_notify(?, ?)")) {
            if (!connection.getAutoCommit()) {
                connection.setAutoCommit(true);
            }
            statement.setString(1, channel);
            statement.setString(2, json.writeValueAsString(message));
            statement.execute();
        } catch (SQLException e) {
            throw new IllegalStateException("NOTIFY failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void subscribe(Consumer<Invalidation> listener) {
        listeners.add(listener);
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        thread = Thread.ofPlatform().daemon().name("dictman-listen").start(this::listen);
    }

    private void listen() {
        while (running) {
            try (Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(true);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("LISTEN " + channel);
                }
                PGConnection pg = connection.unwrap(PGConnection.class);
                while (running) {
                    PGNotification[] notifications = pg.getNotifications(POLL_MILLIS);
                    if (notifications == null) {
                        continue;
                    }
                    for (PGNotification n : notifications) {
                        deliver(n.getParameter());
                    }
                }
            } catch (SQLException | RuntimeException e) {
                if (!running) {
                    return;
                }
                log.warn("dictman: LISTEN " + channel + " interrupted, reconnecting: " + e);
                try {
                    Thread.sleep(RECONNECT_MILLIS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void deliver(String payload) {
        Invalidation message;
        try {
            message = json.readValue(payload, Invalidation.class);
        } catch (RuntimeException e) {
            log.warn("dictman: ignored invalidation payload: " + payload);
            return;
        }
        for (Consumer<Invalidation> listener : listeners) {
            try {
                listener.accept(message);
            } catch (RuntimeException e) {
                log.warn("dictman: invalidation listener failed: " + e);
            }
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        Thread current = thread;
        if (current != null) {
            current.interrupt();
            thread = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
