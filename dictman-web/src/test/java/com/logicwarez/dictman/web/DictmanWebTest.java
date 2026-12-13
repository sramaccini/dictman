package com.logicwarez.dictman.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The REST API end to end on a real server, with the in-memory store and a header-based access policy. */
@SpringBootTest(classes = DictmanWebTest.TestApp.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"dictman.web.enabled=true", "dictman.tenant.mode=overlay", "dictman.web.tenant-header=X-Tenant"})
class DictmanWebTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        DictionaryStore dictionaryStore() {
            return new InMemoryDictionaryStore();
        }

        /** Readers: everybody; writers: requests with X-Role: admin. */
        @Bean
        DictmanAccessPolicy dictmanAccessPolicy() {
            return new DictmanAccessPolicy() {
                @Override
                public boolean canRead(HttpServletRequest request) {
                    return true;
                }

                @Override
                public boolean canWrite(HttpServletRequest request) {
                    return "admin".equals(request.getHeader("X-Role"));
                }
            };
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    record Response(int status, JsonNode body, String etag) {
    }

    private Response call(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json");
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = response.body().isBlank() ? null : JSON.readTree(response.body());
        return new Response(response.statusCode(), json, response.headers().firstValue("ETag").orElse(null));
    }

    private Response admin(String method, String path, String body, String... headers) throws Exception {
        String[] all = new String[headers.length + 2];
        all[0] = "X-Role";
        all[1] = "admin";
        System.arraycopy(headers, 0, all, 2, headers.length);
        return call(method, path, body, all);
    }

    @Test
    void dictionariesEntriesAndErrors() throws Exception {
        String base = "/api/v1/dictionaries";
        assertThat(call("POST", base, "{\"code\":\"color\",\"name\":\"Colors\"}").status()).isEqualTo(403);
        assertThat(admin("POST", base, "{\"code\":\"color\",\"name\":\"Colors\"}").status()).isEqualTo(201);
        assertThat(admin("POST", base, "{\"code\":\"Bad\",\"name\":\"x\"}").body().get("status").asInt())
                .isEqualTo(400);

        Response red = admin("POST", base + "/color/entries",
                "{\"code\":\"R\",\"label\":\"Red\",\"labels\":{\"it\":\"Rosso\"},\"attributes\":{\"hex\":\"#f00\"}}");
        assertThat(red.status()).isEqualTo(201);
        assertThat(red.etag()).isEqualTo("\"0\"");
        assertThat(admin("POST", base + "/color/entries", "{\"code\":\"R\",\"label\":\"Again\"}").status())
                .isEqualTo(409);

        assertThat(call("GET", base + "/color/decode/R?lang=it", null).body().get("label").asString())
                .isEqualTo("Rosso");
        assertThat(call("GET", base + "/color/encode?label=red", null).body().get("code").asString())
                .isEqualTo("R");
        assertThat(call("GET", base + "/color/decode/X", null).status()).isEqualTo(404);
        assertThat(call("GET", base + "/nope/entries", null).body().get("type").asString())
                .endsWith("/dictionary-not-found");

        assertThat(admin("PUT", base + "/color/entries/R", "{\"label\":\"Scarlet\"}").status())
                .as("If-Match required").isEqualTo(428);
        Response updated = admin("PUT", base + "/color/entries/R", "{\"label\":\"Scarlet\"}", "If-Match", "\"0\"");
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.etag()).isEqualTo("\"1\"");
        assertThat(admin("PUT", base + "/color/entries/R", "{\"label\":\"Old\"}", "If-Match", "\"0\"").status())
                .isEqualTo(409);

        Response imported = admin("POST", base + "/color/entries:import?mode=MERGE",
                "[{\"code\":\"G\",\"label\":\"Green\"},{\"code\":\"B\",\"label\":\"Blue\",\"active\":false}]");
        assertThat(imported.body().get("inserted").asInt()).isEqualTo(2);
        assertThat(call("GET", base + "/color/entries", null).body()).hasSize(2);
        assertThat(call("GET", base + "/color/entries?includeInactive=true", null).body()).hasSize(3);

        assertThat(admin("DELETE", base + "/color/entries/G", null).status()).isEqualTo(204);
    }

    @Test
    void tenantHeaderOnlyForWriters() throws Exception {
        String base = "/api/v1/dictionaries";
        admin("POST", base, "{\"code\":\"size\",\"name\":\"Sizes\"}");
        admin("POST", base + "/size/entries", "{\"code\":\"M\",\"label\":\"Medium\"}");
        admin("POST", base + "/size/entries", "{\"code\":\"M\",\"label\":\"Regular\"}", "X-Tenant", "acme");

        assertThat(call("GET", base + "/size/decode/M", null, "X-Tenant", "acme").status()).isEqualTo(403);
        assertThat(admin("GET", base + "/size/decode/M", null, "X-Tenant", "acme").body().get("label").asString())
                .isEqualTo("Regular");
        assertThat(call("GET", base + "/size/decode/M", null).body().get("label").asString()).isEqualTo("Medium");
        assertThat(admin("GET", base + "/size/entries?own=true", null, "X-Tenant", "acme").body()).hasSize(1);
    }

    @Test
    void mappings() throws Exception {
        String base = "/api/v1/dictionaries";
        admin("POST", base, "{\"code\":\"status\",\"name\":\"Status\"}");
        admin("POST", base, "{\"code\":\"sap.status\",\"name\":\"SAP status\"}");
        admin("POST", base + "/status/entries:import", "[{\"code\":\"NEW\",\"label\":\"New\"},"
                + "{\"code\":\"OPEN\",\"label\":\"Open\"}]");
        admin("POST", base + "/sap.status/entries", "{\"code\":\"0010\",\"label\":\"Open\"}");
        assertThat(admin("POST", "/api/v1/mappings",
                "{\"code\":\"status-sap\",\"source\":\"status\",\"target\":\"sap.status\"}").status()).isEqualTo(201);
        assertThat(admin("POST", "/api/v1/mappings/status-sap/entries:import", "{\"NEW\":\"0010\",\"OPEN\":\"0010\"}")
                .body().get("inserted").asInt()).isEqualTo(2);

        assertThat(call("GET", "/api/v1/mappings/status-sap/translate/NEW", null).body().get("target").asString())
                .isEqualTo("0010");
        assertThat(call("GET", "/api/v1/mappings/status-sap/reverse/0010", null).body().get("sources"))
                .hasSize(2);
        assertThat(admin("PUT", "/api/v1/mappings/status-sap/entries/NEW", "{\"target\":\"9999\"}").status())
                .isEqualTo(400);
        assertThat(admin("DELETE", base + "/sap.status/entries/0010", null).status()).isEqualTo(409);
        assertThat(admin("DELETE", "/api/v1/mappings/status-sap/entries/OPEN", null).status()).isEqualTo(204);
        assertThat(call("GET", "/api/v1/mappings/status-sap/entries", null).body().size()).isEqualTo(1);
    }
}
