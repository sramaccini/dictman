# dictman: stack tecnico proposto

Data: 13 dicembre 2026. Fonti lette in sola lettura: `sramaccini/authz-library` (commit `eb4f6f1`, 4 dic 2026, v2.9.0-SNAPSHOT) e `sramaccini/open-devtrack` (commit `a727221`, 3 dic 2026, 1.0.0-rc.23).
Le voci marcate **[ipotesi]** sono mie proposte, non scelte già presenti nei due progetti.

## 1. Stack proposto

| Area | Scelta | Da dove viene |
|---|---|---|
| Linguaggio | Java 25 (Temurin 25), `java.version` 25 | entrambi; ADR-02 di open-devtrack |
| Framework | Spring Boot 4.1.2 come parent (`spring-boot-starter-parent`); chi usa la libreria deve stare sulla linea 4.1.x | entrambi |
| Build | Maven multi-modulo: parent/aggregatore `pom` + moduli libreria + `examples/` non pubblicato; `maven-source-plugin` per pubblicare i sorgenti | authz-library |
| Coordinate | `com.logicwarez.dictman`, versione iniziale `0.1.0-SNAPSHOT` **[ipotesi]** | stesso namespace `com.logicwarez.*` dei due progetti |
| Integrazione Spring | Una `@AutoConfiguration` per modulo, registrata in `META-INF/spring/...AutoConfiguration.imports`; bean con `@ConditionalOnMissingBean`, moduli attivabili con `@ConditionalOnProperty`; proprietà come `record` con `@ConfigurationProperties("dictman.…")` e `@DefaultValue` | authz-library |
| Persistenza | PostgreSQL con `JdbcClient` (niente JPA nella libreria) | authz-rbac |
| Migrazioni | Flyway con istanza privata (non un bean `Flyway`, per non spegnere quello dell'applicazione), schema configurabile e tabella di history propria, es. `dictman_schema_history` | authz-rbac (`RbacSchemaMigrator`, `authz_schema_history`) |
| Cache distribuita | Redis tramite Spring Data Redis come implementazione di riferimento, dietro un'interfaccia SPI della libreria **[ipotesi, vedi §3]** | Redis è già nell'infrastruttura di entrambi (Spring Session) |
| API REST di amministrazione (opzionale) | `spring-boot-starter-webmvc` + `validation`, Problem Details, `swagger-annotations-jakarta` 2.2.55; springdoc 3.1.1 solo nei test per generare l'OpenAPI in `docs/` | authz-rbac |
| Test | JUnit 5 (`spring-boot-starter-test`), Testcontainers (`spring-boot-testcontainers`, `testcontainers-postgresql`, `testcontainers-junit-jupiter`) per PostgreSQL e Redis | entrambi |
| CI | GitHub Actions, `mvn -B verify` su push e pull request | entrambi |
| Sicurezza dipendenze | Dependabot settimanale raggruppato (maven + github-actions), CodeQL, SBOM CycloneDX + OSV-Scanner | solo open-devtrack; proposto di adottarlo **[ipotesi]** |
| Release | Tag `vX.Y.Z` uguale alla versione del pom → `mvn deploy` su GitHub Packages, profilo `central` (javadoc, GPG, `central-publishing-maven-plugin`) attivo se ci sono i secret, GitHub Release con le note prese dal CHANGELOG | authz-library |
| Changelog e versioni | Keep a Changelog 1.1.0 + SemVer, sezione `[Unreleased]` scritta a mano | entrambi |
| Commit | Conventional Commits in inglese con scope; nessun trailer (`Co-Authored-By`, ecc.) | AGENTS.md di open-devtrack |
| Lingua | Codice, commenti, test, documentazione e log in inglese | entrambi (authz tradotto in inglese in Unreleased) |
| Formattazione | `.editorconfig`: UTF-8, LF, 2 spazi (4 in Java), newline finale | open-devtrack |
| Licenza | MPL-2.0 | entrambi |
| Documentazione | `README.md`, `CHANGELOG.md`, `HANDOFF.md`, `AGENTS.md` con le regole, decisioni come ADR in `docs/adr-NN-*.md` | entrambi (ADR solo in open-devtrack) |
| Sviluppo locale | `docker-compose.yml` con PostgreSQL 17 e Redis 7.4 | authz-library |

## 2. Moduli (decisi in ADR-01)

Sul modello di authz-library (`authz-session`, `authz-rbac`, `authz-bff`):

| Modulo | Contenuto |
|---|---|
| `dictman-core` | Modello (dizionario, voce, mappatura di transcodifica), facciate `Dictionaries` (lettura) e `DictionaryAdmin` (scrittura); SPI `DictionaryCache` e `TenantResolver`; cache locale Caffeine come default |
| `dictman-jdbc` | `DictionaryStore` su PostgreSQL con `JdbcClient` e migrazioni Flyway private |
| `dictman-cache-redis` | `DictionaryCache` su Redis, con invalidazione tra istanze (pub/sub) dopo ogni scrittura |
| `dictman-web` | API REST di amministrazione, decodifica e transcodifica (nella v1, spenta per default) |
| `dictman-spring-boot-starter` | Auto-configurazione e dipendenze tipiche |
| `examples/dictman-demo-app` | App che assembla i moduli, non pubblicata |

## 3. Cache "pluggable"

Deciso in [ADR-01](adr-01-dictionary-api-and-cache.md): SPI propria `DictionaryCache` (provider `none`, `local`,
`redis`, `spring`), cache per dizionario intero, invalidazione tra nodi via Redis pub/sub o PostgreSQL
`LISTEN/NOTIFY`.

## 4. Differenze tra i due progetti

| Aspetto | authz-library | open-devtrack |
|---|---|---|
| Tipo | Libreria multi-modulo (3 moduli + esempio) | Applicazione: monolite modulare (Spring Modulith 2.1.2) + front end Quadrava |
| Persistenza | `JdbcClient` + Flyway privato | JPA + jOOQ + Flyway gestito da Spring Boot, uno schema per modulo |
| Redis | Spring Session Data Redis | Lo stesso (via authz) + rate limiting; nessun `@Cacheable` o `CacheManager` in nessuno dei due |
| Branch principale | `master` | `main` |
| Azioni GitHub | `checkout@v4`, `setup-java@v4`, `ubuntu-latest` | `@v5`, `ubuntu-24.04`, `concurrency`, permessi espliciti, cache Maven condivisa |
| Qualità/sicurezza | Solo build e test | + CodeQL, OSV-Scanner su SBOM CycloneDX, Dependabot |
| Pubblicazione | GitHub Packages + Maven Central (opzionale) | Immagine Docker, deploy |
| File di progetto | README, CHANGELOG, HANDOFF | + AGENTS.md, CONTRIBUTING, CLA, SECURITY, NOTICE, TRADEMARKS, template di issue e PR, `.editorconfig` |
| Osservabilità | – | Actuator + Micrometer Prometheus |

Per dictman, che è una libreria, conviene la struttura di authz-library con l'igiene di repository di open-devtrack (branch `main`, azioni v5, Dependabot, CodeQL, `.editorconfig`, AGENTS.md).

## 5. Domande aperte

1. groupId `com.logicwarez.dictman` e nome del repository GitHub: vanno bene? (lo scheletro usa queste coordinate
   e il nome `dictman`)
2. Pubblicazione anche su Maven Central da subito, o solo GitHub Packages?
3. Metriche Micrometer sulla cache (hit/miss), opzionali se c'è Actuator? (ADR-01 le prevede; si possono togliere)

Risolte in ADR-01: API REST nella v1 (sì), multi-tenant (globali con sovrascritture per tenant), descrizioni
multilingua (sì).
