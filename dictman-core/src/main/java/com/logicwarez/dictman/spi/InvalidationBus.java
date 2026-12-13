package com.logicwarez.dictman.spi;

import java.util.function.Consumer;

/** Transport of {@link Invalidation} messages between nodes: none, Redis pub/sub, PostgreSQL LISTEN/NOTIFY. */
public interface InvalidationBus {

    void publish(Invalidation message);

    /** Registers the listener of the messages coming from every node, this one included. */
    void subscribe(Consumer<Invalidation> listener);

    /** Single node: messages go nowhere. */
    static InvalidationBus none() {
        return new InvalidationBus() {
            @Override
            public void publish(Invalidation message) {
            }

            @Override
            public void subscribe(Consumer<Invalidation> listener) {
            }
        };
    }
}
