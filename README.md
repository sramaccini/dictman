# dictman

Spring Boot libraries for **code/description dictionaries** (order statuses, reasons, provinces, …) and **code
translation between systems** (internal code ↔ SAP code ↔ ISTAT code), read from a cache that can be local or
distributed, with writes that invalidate the cache on every node.

- Lookup: `decode` (code → description), `encode` (description → code), lists of active entries valid on a day.
- Localized descriptions (BCP 47 tags, `pt-BR` → `pt` → default label).
- Validity periods `[validFrom, validTo)` and inactive entries that still decode historical data.
- Hierarchies: parent entries in the same dictionary or in a parent dictionary (region → province).
- Code translation with mappings between two dictionaries, readable both ways.
- Multi-tenant: global dictionaries, per-tenant overrides of entries and mapping pairs.
- Pluggable cache: none, local (Caffeine), Redis with a near cache, any Spring `CacheManager`.
- Invalidation between nodes: Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`, plus a periodic revision check.
- Optional REST API with Problem Details and `ETag`/`If-Match`.

Design and decisions: [docs/adr-01-dictionary-api-and-cache.md](docs/adr-01-dictionary-api-and-cache.md).

## Modules

| Module | Content |
|---|---|
| `dictman-core` | API (`Dictionaries`, `DictionaryAdmin`), model, SPIs (`DictionaryCache`, `TenantResolver`, `AuditorResolver`, `InvalidationBus`), local cache, auto-configuration, `@DictionaryCode` |
| `dictman-jdbc` | PostgreSQL store with `JdbcClient`, private Flyway migrations, `LISTEN/NOTIFY` bus |
| `dictman-cache-redis` | Redis cache with near cache and pub/sub bus |
| `dictman-web` | REST API (`/api/v1/dictionaries`, `/api/v1/mappings`) |
| `dictman-spring-boot-starter` | core + jdbc + PostgreSQL driver |
| `examples/dictman-demo-app` | Example application (not published) |

Requirements: Java 25, Spring Boot 4.2.x, PostgreSQL (tested on 17), Redis 7 for the Redis provider.

## Usage

```xml
<dependency>
    <groupId>com.logicwarez.dictman</groupId>
    <artifactId>dictman-spring-boot-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

The tables are created at startup in the `dictman` schema, with their own Flyway history
(`dictman_schema_history`): the application's migrations are not affected.

```java
@Service
class OrderView {
    private final Dictionaries dictionaries;

    String status(Order order, Locale locale) {
        return dictionaries.decode("order.status", order.status(), locale).orElse(order.status());
    }

    String sapStatus(Order order) {
        return dictionaries.translate("order.status-sap", order.status()).orElseThrow();
    }
}

record OrderRequest(@NotNull @DictionaryCode("order.status") String status) { }
```

```java
admin.create(NewDictionary.of("order.status", "Order status"));
admin.addEntry("order.status", new NewEntry("NEW", EntryValues.of("New").withLabel("it", "Nuovo")));
admin.forTenant("acme").addEntry("order.status", NewEntry.of("NEW", "Fresh")); // override for one tenant
```

## Configuration

```yaml
dictman:
  schema: dictman                 # empty: the connection's default schema
  tenant:
    mode: none                    # none | overlay
  i18n:
    use-request-locale: false     # reads without a locale use LocaleContextHolder
  cache:
    type: local                   # none | local | redis | spring
    ttl: 1h
    max-dictionaries: 1000
    invalidation: auto            # none | redis | postgres | auto (redis with the redis cache)
    revision-check: 1m            # 0: off
    redis:
      key-prefix: "dictman:"
      channel: "dictman:invalidation"
    spring:
      cache-name: dictman
  web:
    enabled: false
    base-path: /api/v1/dictionaries
    mappings-path: /api/v1/mappings
    tenant-header: ""             # e.g. X-Tenant, honoured only for writers
    read-permission: ""           # Spring Security authority; empty: any authenticated caller
    write-permission: dictman.admin
```

Beans the application can provide: `TenantResolver` (current tenant, e.g. from the session), `AuditorResolver`
(current user for the audit), `DictmanAccessPolicy` (REST permissions), `DictionaryCache`, `InvalidationBus`.
Without Spring Security and without a `DictmanAccessPolicy`, the REST API is read-only.

### With authz-library

dictman does not depend on authz-library. With `authz-session` the principal is the `SessionContext`, so the
tenant and the auditor come from it:

```java
@Bean
TenantResolver dictmanTenantResolver() {
    return () -> currentSession().map(SessionContext::tenantId);
}

@Bean
AuditorResolver dictmanAuditorResolver() {
    return () -> currentSession().map(SessionContext::username);
}

static Optional<SessionContext> currentSession() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null && auth.getPrincipal() instanceof SessionContext s ? Optional.of(s) : Optional.empty();
}
```

The permissions of `authz-session` are Spring Security authorities, so the default `DictmanAccessPolicy` works with
`dictman.web.read-permission` and `dictman.web.write-permission` set to permission names.

## Build

```
mvn verify
```

The PostgreSQL and Redis tests use Testcontainers and are skipped without Docker. `docker compose up -d` starts
the infrastructure of the demo application.

## Licence

[MPL-2.0](LICENSE).
