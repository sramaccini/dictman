package com.logicwarez.dictman.redis;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import com.logicwarez.dictman.spi.Invalidation;
import com.logicwarez.dictman.spi.InvalidationBus;

import tools.jackson.databind.json.JsonMapper;

/** Invalidation between nodes with Redis pub/sub on {@code dictman.cache.redis.channel}. */
public class RedisInvalidationBus implements InvalidationBus, MessageListener {

    private static final Log log = LogFactory.getLog(RedisInvalidationBus.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final String channel;
    private final List<Consumer<Invalidation>> listeners = new CopyOnWriteArrayList<>();

    public RedisInvalidationBus(StringRedisTemplate redis, RedisMessageListenerContainer container, JsonMapper json,
                                String channel) {
        this.redis = redis;
        this.json = json;
        this.channel = channel;
        container.addMessageListener(this, new ChannelTopic(channel));
    }

    @Override
    public void publish(Invalidation message) {
        redis.convertAndSend(channel, json.writeValueAsString(message));
    }

    @Override
    public void subscribe(Consumer<Invalidation> listener) {
        listeners.add(listener);
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        Invalidation invalidation;
        try {
            invalidation = json.readValue(message.getBody(), Invalidation.class);
        } catch (RuntimeException e) {
            log.warn("dictman: ignored invalidation message on " + channel);
            return;
        }
        for (Consumer<Invalidation> listener : listeners) {
            try {
                listener.accept(invalidation);
            } catch (RuntimeException e) {
                log.warn("dictman: invalidation listener failed: " + e);
            }
        }
    }
}
