package com.logicwarez.dictman.autoconfigure;

import java.util.Optional;

import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.cache.NoDictionaryCache;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;
import com.logicwarez.dictman.validation.DictionaryCode;

import static org.assertj.core.api.Assertions.assertThat;

class DictmanAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DictmanAutoConfiguration.class));

    @Configuration(proxyBeanMethods = false)
    static class StoreConfig {
        @Bean
        DictionaryStore store() {
            return new InMemoryDictionaryStore();
        }

        @Bean
        LocalValidatorFactoryBean validator() {
            return new LocalValidatorFactoryBean();
        }
    }

    record Order(@DictionaryCode("color") String color) {
    }

    @Test
    void nothingWithoutAStore() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(Dictionaries.class));
    }

    @Test
    void defaultsWithAStore() {
        runner.withUserConfiguration(StoreConfig.class).run(ctx -> {
            assertThat(ctx).hasSingleBean(Dictionaries.class).hasSingleBean(DictionaryAdmin.class)
                    .hasSingleBean(RevisionCheckScheduler.class);
            assertThat(ctx.getBean(DictionaryCache.class)).isInstanceOf(LocalDictionaryCache.class);
            assertThat(ctx.getBean(RevisionCheckScheduler.class).isRunning()).isTrue();

            DictionaryAdmin admin = ctx.getBean(DictionaryAdmin.class);
            admin.create(NewDictionary.of("color", "Colors"));
            admin.addEntry("color", NewEntry.of("R", "Red"));
            assertThat(ctx.getBean(Dictionaries.class).decode("color", "R")).contains("Red");

            Validator validator = ctx.getBean(Validator.class);
            assertThat(validator.validate(new Order("R"))).isEmpty();
            assertThat(validator.validate(new Order(null))).isEmpty();
            assertThat(validator.validate(new Order("X"))).singleElement()
                    .satisfies(v -> assertThat(v.getMessage()).isEqualTo("must be a valid code of dictionary color"));
        });
    }

    @Test
    void cacheTypeNoneAndTenantsFromTheResolver() {
        runner.withUserConfiguration(StoreConfig.class)
                .withPropertyValues("dictman.cache.type=none", "dictman.tenant.mode=overlay")
                .withBean(TenantResolver.class, () -> () -> Optional.of("acme"))
                .run(ctx -> {
                    assertThat(ctx.getBean(DictionaryCache.class)).isInstanceOf(NoDictionaryCache.class);
                    assertThat(ctx.getBean(RevisionCheckScheduler.class).isRunning()).isFalse();
                    DictionaryAdmin admin = ctx.getBean(DictionaryAdmin.class);
                    admin.create(NewDictionary.of("color", "Colors"));
                    admin.addEntry("color", NewEntry.of("R", "Acme red"));
                    assertThat(admin.forTenant(null).ownEntries("color")).isEmpty();
                    assertThat(ctx.getBean(Dictionaries.class).decode("color", "R")).contains("Acme red");
                    assertThat(ctx.getBean(Dictionaries.class).forTenant(null).decode("color", "R")).isEmpty();
                });
    }

    @Test
    void redisWithoutTheModuleFailsClearly() {
        runner.withUserConfiguration(StoreConfig.class).withPropertyValues("dictman.cache.type=redis")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("dictman-cache-redis"));
    }
}
