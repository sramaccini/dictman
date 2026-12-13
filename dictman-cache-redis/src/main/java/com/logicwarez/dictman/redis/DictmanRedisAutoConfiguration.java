package com.logicwarez.dictman.redis;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import com.logicwarez.dictman.autoconfigure.DictmanProperties;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.InvalidationBus;

import tools.jackson.databind.json.JsonMapper;

/**
 * Redis provider of dictman: the cache with {@code dictman.cache.type: redis}, the pub/sub bus with
 * {@code dictman.cache.invalidation: redis}, or {@code auto} together with the redis cache. Uses the application's
 * Redis connection. Runs before {@code DictmanAutoConfiguration}, whose defaults step aside.
 */
@AutoConfiguration(afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        beforeName = "com.logicwarez.dictman.autoconfigure.DictmanAutoConfiguration")
@ConditionalOnClass(StringRedisTemplate.class)
@ConditionalOnBean(RedisConnectionFactory.class)
@EnableConfigurationProperties(DictmanProperties.class)
public class DictmanRedisAutoConfiguration {

    /** Private mapper: the application's Jackson customizations do not change what is shared between nodes. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    @ConditionalOnMissingBean(DictionaryCache.class)
    @ConditionalOnProperty(name = "dictman.cache.type", havingValue = "redis")
    RedisDictionaryCache dictionaryCache(RedisConnectionFactory connectionFactory, DictmanProperties properties) {
        DictmanProperties.Cache cache = properties.cache();
        return new RedisDictionaryCache(new StringRedisTemplate(connectionFactory),
                new LocalDictionaryCache(cache.maxDictionaries(), cache.ttl()), JSON, cache.redis().keyPrefix(),
                cache.ttl());
    }

    @Bean
    @ConditionalOnMissingBean(name = "dictmanRedisListenerContainer")
    @ConditionalOnExpression(RedisBus.CONDITION)
    RedisMessageListenerContainer dictmanRedisListenerContainer(RedisConnectionFactory connectionFactory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        return container;
    }

    @Bean
    @ConditionalOnMissingBean(InvalidationBus.class)
    @ConditionalOnExpression(RedisBus.CONDITION)
    RedisInvalidationBus dictmanInvalidationBus(RedisConnectionFactory connectionFactory,
                                                RedisMessageListenerContainer dictmanRedisListenerContainer,
                                                DictmanProperties properties) {
        return new RedisInvalidationBus(new StringRedisTemplate(connectionFactory), dictmanRedisListenerContainer,
                JSON, properties.cache().redis().channel());
    }

    static final class RedisBus {
        /** invalidation=redis, or invalidation=auto (default) with type=redis; case-insensitive like the enums. */
        static final String CONDITION = "'${dictman.cache.invalidation:auto}'.toLowerCase() == 'redis'"
                + " or ('${dictman.cache.invalidation:auto}'.toLowerCase() == 'auto'"
                + " and '${dictman.cache.type:local}'.toLowerCase() == 'redis')";

        private RedisBus() {
        }
    }
}
