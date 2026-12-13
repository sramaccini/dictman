package com.logicwarez.dictman.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Generates the OpenAPI definition of the REST API with springdoc and compares it with
 * docs/dictman-openapi-spec.json: if a controller changes and the definition does not, the build fails.
 * To update it: {@code mvn -pl dictman-web -am test -Dtest=DictmanOpenApiTest -Dsurefire.failIfNoSpecifiedTests=false
 * -Dopenapi.update=true}. The generated copy is always left in target/dictman-openapi-spec.json.
 */
@SpringBootTest(classes = DictmanOpenApiTest.TestApp.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"dictman.web.enabled=true", "springdoc.writer-with-order-by-keys=true",
                "springdoc.paths-to-match=/api/v1/**"})
class DictmanOpenApiTest {

    static final Path SPEC = Path.of("..", "docs", "dictman-openapi-spec.json");

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    @LocalServerPort
    int port;

    @Test
    void definitionUpToDate() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        // LF everywhere, to get the same file on Windows and in CI
        String generated = JSON.writeValueAsString(JSON.readTree(response.body())).replace("\r\n", "\n") + "\n";

        Files.writeString(Path.of("target", SPEC.getFileName().toString()), generated, StandardCharsets.UTF_8);
        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(SPEC, generated, StandardCharsets.UTF_8);
            return;
        }
        assertThat(Files.readString(SPEC, StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .as("%s does not match the controllers: regenerate it with -Dopenapi.update=true (see javadoc)", SPEC)
                .isEqualTo(generated);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        DictionaryStore dictionaryStore() {
            return new InMemoryDictionaryStore();
        }

        @Bean
        OpenAPI dictmanOpenApi() {
            return new OpenAPI()
                    .servers(java.util.List.of(new Server().url("http://localhost:8080")
                            .description("Application with dictman-web")))
                    .info(new Info().title("dictman - REST API").version("v1").description("""
                    Dictionaries (code ↔ description), their entries and the code translation between dictionaries.

                    **Tenant**: from the application's TenantResolver; with `dictman.web.tenant-header` set, callers \
                    allowed to write can choose it with that header (`-` selects the global rows).

                    **Optimistic locking**: `GET` returns an `ETag` with the version; `PUT` requires `If-Match` \
                    (428 without it, 409 when the version changed).

                    **Errors**: `application/problem+json` (RFC 9457): 400 invalid input, 403 access denied, \
                    404 not found, 409 conflicts (duplicates, versions, references still in use, ambiguities)."""));
        }
    }
}
