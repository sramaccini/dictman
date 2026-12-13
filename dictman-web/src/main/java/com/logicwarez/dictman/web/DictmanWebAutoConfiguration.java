package com.logicwarez.dictman.web;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.autoconfigure.DictmanAutoConfiguration;
import com.logicwarez.dictman.autoconfigure.DictmanProperties;

/**
 * REST API of dictman, on with {@code dictman.web.enabled=true} in a servlet application. Protecting the routes
 * beyond {@link DictmanAccessPolicy} (CSRF, authentication) is up to the application's security configuration.
 */
@AutoConfiguration(after = DictmanAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "dictman.web.enabled", havingValue = "true")
@ConditionalOnBean({Dictionaries.class, DictionaryAdmin.class})
@EnableConfigurationProperties(DictmanProperties.class)
@Import({DictionaryController.class, MappingController.class, DictmanExceptionHandler.class})
public class DictmanWebAutoConfiguration {

    private static final Log log = LogFactory.getLog(DictmanWebAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    WebSupport dictmanWebSupport(Dictionaries dictionaries, DictionaryAdmin admin, DictmanAccessPolicy policy,
                                 DictmanProperties properties) {
        return new WebSupport(dictionaries, admin, policy, properties.web().tenantHeader());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.security.core.context.SecurityContextHolder")
    static class WithSpringSecurity {

        @Bean
        @ConditionalOnMissingBean
        DictmanAccessPolicy dictmanAccessPolicy(DictmanProperties properties) {
            return new AuthorityAccessPolicy(properties.web().readPermission(), properties.web().writePermission());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingClass("org.springframework.security.core.context.SecurityContextHolder")
    static class WithoutSpringSecurity {

        @Bean
        @ConditionalOnMissingBean
        DictmanAccessPolicy dictmanAccessPolicy() {
            log.info("dictman: no Spring Security and no DictmanAccessPolicy bean: the REST API is read-only");
            return DictmanAccessPolicy.readOnly();
        }
    }
}
