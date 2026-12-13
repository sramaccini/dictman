# ADR-01: API dei dizionari e cache distribuita pluggable

Stato: **Accettato** (13 dicembre 2026) — scelte D1–D6 nella sezione «Decisioni prese»

## Contesto

dictman è una libreria Spring Boot per gestire **dizionari di codifica/decodifica**: tabelle di voci
`codice → descrizione` (stati, causali, tipologie, province, …) che le applicazioni leggono molto spesso e modificano di
rado. Servono letture veloci da cache, una cache **distribuita e intercambiabile**, e operazioni di inserimento,
modifica e cancellazione che invalidino la cache su tutti i nodi.

Le tecnologie si allineano a quelle già in uso in **authz-library** (2.9.0-SNAPSHOT) e **open-devtrack**, verificate
nei sorgenti:

| Tema | authz-library / open-devtrack | dictman |
|---|---|---|
| Linguaggio | Java 25 | Java 25 |
| Framework | `spring-boot-starter-parent` 4.1.2 | 4.2.0 (deciso il 13 dicembre 2026) |
| Build | Maven multi-modulo, parent aggregatore | idem (`dictman-parent`) |
| Coordinate | `com.logicwarez.authz` | `com.logicwarez.dictman` |
| Persistenza | PostgreSQL, `JdbcClient` (niente JPA nella libreria) | idem |
| Migrazioni | Flyway **privato** con tabella di storia propria (`RbacSchemaMigrator`), schema configurabile (`RbacJdbc`) | idem: `DictmanSchemaMigrator`, `dictman_schema_history` |
| Proprietà | `@ConfigurationProperties` come `record` con `@DefaultValue` | idem, prefisso `dictman` |
| Auto-config | `@AutoConfiguration` + `AutoConfiguration.imports`, bean opzionali con `@ConditionalOnProperty` | idem |
| Distribuito | Redis (`spring-boot-starter-data-redis`, sessioni) | Redis come provider distribuito predefinito |
| API REST | Spring MVC, Problem Details, `swagger-annotations-jakarta`, springdoc solo nei test | idem |
| Test | `spring-boot-testcontainers`, PostgreSQL e Redis reali | idem |
| Licenza e rilascio | MPL-2.0, solo GitHub Packages (Maven Central rinviato) | idem |
| Convenzioni | ADR in `docs/`, tutto in inglese, Conventional Commits | idem (questa bozza è in italiano per la discussione) |

## Decisione

### 1. Moduli Maven

```
dictman-parent
├── dictman-core            API pubblica, modello, SPI della cache, dello store e del tenant; nessuna dipendenza da Spring Web
├── dictman-jdbc            store su PostgreSQL con JdbcClient e migrazioni Flyway private
├── dictman-cache-redis     provider distribuito: Redis + near cache locale + invalidazione pub/sub
├── dictman-web             API REST di amministrazione, lettura e transcodifica (D6: nella v1)
├── dictman-spring-boot-starter   solo dipendenze tipiche (core, jdbc, driver PostgreSQL)
└── examples/dictman-demo-app
```

Nessun modulo Hazelcast nella v1 (D3): un provider ulteriore resta possibile implementando `DictionaryCache` in un
modulo nuovo.

Ogni modulo ha la propria `@AutoConfiguration` (come authz-library): `dictman-jdbc` e `dictman-cache-redis`
registrano store, cache e bus prima di `DictmanAutoConfiguration` del core, i cui default si fanno da parte.

Il provider in memoria (Caffeine, versione gestita da Spring Boot) sta nel core: nessun modulo in più per il caso
semplice. Un provider distribuito si attiva aggiungendo il suo jar e impostando `dictman.cache.type`.

### 2. Modello dati

**Dizionario** (`Dictionary`)

| Campo | Note |
|---|---|
| `code` | identificativo stabile, `^[a-z][a-z0-9_.-]{0,63}$` (es. `order.status`) |
| `name`, `description` | testi per l'amministrazione |
| `parentDictionary` | facoltativo: dizionario delle voci padre (es. `province` → `region`), vedi gerarchie (D5) |
| `revision` | `long`, nuovo valore della sequenza unica `dictman_revision_seq` a **ogni** scrittura globale sul dizionario o sulle sue voci: è la versione usata dalla cache |
| `version` | optimistic locking del record del dizionario |
| `createdAt/By`, `updatedAt/By` | audit |

Un dizionario è sempre definito a livello **globale**; i tenant non creano dizionari propri ma **sovrascrivono**
le voci di quelli globali (D4, sotto).

**Voce** (`Entry`)

| Campo | Note |
|---|---|
| `code` | codice della voce, unico nel dizionario (case-sensitive) |
| `label` | descrizione predefinita |
| `labels` | `Map<String, String>` per tag BCP 47, descrizioni localizzate (D5), colonna `jsonb` |
| `parentCode` | facoltativo: codice della voce padre, nel `parentDictionary` se impostato, altrimenti nello stesso dizionario (D5) |
| `attributes` | `Map<String, Object>` in `jsonb`, dati aggiuntivi liberi (es. colore) |
| `sortOrder` | ordinamento nelle liste |
| `active` | voce non più selezionabile ma ancora decodificabile (dati storici) |
| `validFrom`, `validTo` | validità temporale facoltativa, intervallo semiaperto `[validFrom, validTo)` (D5) |
| `version` | optimistic locking |

**Gerarchie (D5).** Due forme, entrambe con `parentCode`: albero nello stesso dizionario (es. categorie e
sottocategorie) oppure tra dizionari (es. ogni voce di `province` ha come padre una voce di `region`). Regole: il padre
deve esistere al momento della scrittura; niente cicli (controllo in scrittura con CTE ricorsiva); non si cancella una
voce che ha figli (`EntryInUseException`); la catena `parentDictionary` tra dizionari non può avere cicli. La validità
temporale del figlio non è vincolata a quella del padre: le letture «a una data» filtrano ogni livello separatamente.

**Tenant con sovrascritture (D4).** `tenant` è un identificatore opaco (`String`) fornito dall'applicazione.

- Le voci globali hanno `tenant = null`; un tenant può aggiungere voci proprie o sovrascrivere una voce globale
  inserendo una riga con lo stesso `code` e il proprio `tenant`. La riga del tenant sostituisce **interamente** quella
  globale (descrizioni, attributi, `active`, validità): niente fusione campo per campo, più facile da capire e da
  mettere in cache.
- Per nascondere una voce globale a un tenant si sovrascrive con `active = false`.
- La vista di un tenant è `globali ∪ sovrascritture del tenant`, unite per `code`. Lo stesso vale per le corrispondenze
  di transcodifica.
- Ogni tenant ha una propria `revision` per dizionario (tabella `dictionary_tenant_revision`). Tutte le revisioni
  vengono dalla stessa sequenza, quindi ogni scrittura produce un valore maggiore di tutti i precedenti (anche dopo
  cancellazione e ricreazione di un dizionario); la revisione effettiva di una vista è
  `max(revisione globale, revisione del tenant)` e cresce a ogni scrittura su una delle due parti.
- Con `dictman.tenant.mode: none` la colonna resta sempre `null` e le API ignorano il tenant.

**Transcodifica (D1).** Una **mappatura** (`Mapping`) collega le voci di due dizionari che rappresentano lo stesso
concetto in sistemi diversi, es. `order.status` (codici interni) ↔ `sap.order.status` (codici SAP).

| Campo `Mapping` | Note |
|---|---|
| `code` | identificativo, stesso formato dei dizionari (es. `order.status-sap`) |
| `source`, `target` | codici dei due dizionari |
| `revision`, `version` | come per i dizionari |

| Campo `MappingEntry` | Note |
|---|---|
| `sourceCode`, `targetCode` | coppia di voci; entrambe devono esistere nei rispettivi dizionari |
| `tenant` | `null` = globale; sovrascritture per tenant come per le voci |

Una mappatura è unidirezionale nella definizione ma leggibile nei due sensi. Più sorgenti possono puntare allo stesso
target (molti-a-uno); una sorgente ha al più un target. La lettura inversa di un target con più sorgenti lancia
`AmbiguousMappingException` (oppure si usa `reverseAll`). Le catene (interno → SAP → ISTAT) non sono automatiche:
servono due mappature e due chiamate, così è sempre chiaro quale passaggio fallisce.

Tabelle (schema configurabile, default `dictman`): `dictionary`, `dictionary_entry` (descrizioni localizzate e
attributi in colonne `jsonb`), `dictionary_tenant_revision`, `mapping`, `mapping_entry`, `mapping_tenant_revision`,
`dictman_audit`, sequenza `dictman_revision_seq`.
Chiave unica `(dictionary_id, coalesce(tenant, ''), code)` per le voci e
`(mapping_id, coalesce(tenant, ''), source_code)` per le corrispondenze; indice su `(dictionary_id, lower(label))`
per la codifica. Le descrizioni localizzate hanno chiave `(entry_id, locale)` con locale come tag BCP 47
(`it`, `en`, `pt-BR`).

### 3. API Java

Due facciate separate, così un'applicazione che legge soltanto non vede i metodi di scrittura.

```java
public interface Dictionaries {                       // lettura, sempre dalla cache
    Optional<Entry> entry(String dictionary, String code);
    Optional<String> decode(String dictionary, String code);              // codice -> descrizione
    Optional<String> decode(String dictionary, String code, Locale locale);
    Optional<String> encode(String dictionary, String label);             // descrizione -> codice
    Optional<String> encode(String dictionary, String label, Locale locale);
    List<Entry> entries(String dictionary);                               // solo attive e valide oggi
    List<Entry> entries(String dictionary, EntryFilter filter);           // incluse inattive, a una data, …
    boolean isValid(String dictionary, String code);                      // per la validazione dei DTO
    DictionarySnapshot snapshot(String dictionary);                       // vista immutabile, per letture in blocco

    // gerarchie (D5)
    Optional<Entry> parent(String dictionary, String code);
    List<Entry> children(String dictionary, String code);                 // nello stesso dizionario
    List<Entry> children(String dictionary, String code, String childDictionary); // es. province di una regione
    List<Entry> ancestors(String dictionary, String code);                // dal padre alla radice

    // transcodifica (D1)
    Optional<String> translate(String mapping, String sourceCode);         // sorgente -> target
    Optional<String> reverse(String mapping, String targetCode);           // target -> sorgente, AmbiguousMappingException
    List<String> reverseAll(String mapping, String targetCode);

    Dictionaries forTenant(String tenant);                                 // vista esplicita di un tenant (D4)
}

public interface DictionaryAdmin {                    // scrittura, transazionale
    Dictionary create(NewDictionary d);
    Dictionary update(String dictionary, DictionaryUpdate u, long expectedVersion);
    void delete(String dictionary);                                       // con tutte le voci e sovrascritture
    List<Entry> ownEntries(String dictionary);                            // righe del solo tenant corrente
    Entry addEntry(String dictionary, NewEntry e);                        // NewEntry(code, EntryValues)
    Entry updateEntry(String dictionary, String code, EntryValues v, long expectedVersion);
    void deleteEntry(String dictionary, String code);
    ImportResult importEntries(String dictionary, List<NewEntry> entries, ImportMode mode); // MERGE | REPLACE

    Mapping createMapping(NewMapping m);
    void deleteMapping(String mapping);
    void putMappingEntry(String mapping, String sourceCode, String targetCode);
    void removeMappingEntry(String mapping, String sourceCode);
    ImportResult importMappingEntries(String mapping, Map<String, String> pairs, ImportMode mode);

    DictionaryAdmin forTenant(String tenant);   // scritture sulle sovrascritture del tenant (D4)
}
```

- **Tenant corrente.** Senza `forTenant` le facciate usano il tenant restituito dall'SPI
  `TenantResolver` (`Optional<String> currentTenant()`); il default restituisce sempre vuoto, cioè vista globale.
  L'applicazione può fornire un resolver basato sulla sessione (es. authz-session) o su un header. `forTenant(null)`
  forza la vista globale.
- **Lingua.** `decode(…, locale)` cerca la descrizione per il locale esatto, poi per la sola lingua (`pt-BR` → `pt`),
  poi usa `label`. Senza locale si usa `LocaleContextHolder` solo se `dictman.i18n.use-request-locale` è attivo
  (default `false`, per non avere sorprese nei job batch).

- **Codifica** = da descrizione a codice, confronto senza maiuscole/minuscole e spazi ai bordi; se due voci hanno la
  stessa descrizione `encode` lancia `AmbiguousLabelException` (vedi D1 per la transcodifica tra sistemi).
- **Decodifica** di un codice sconosciuto: `Optional.empty()`; una variante `decodeOrCode` restituisce il codice stesso,
  comoda nelle viste.
- **Errori**: `DictionaryNotFoundException`, `EntryNotFoundException`, `MappingNotFoundException`,
  `DuplicateCodeException`, `EntryInUseException` (figli o corrispondenze che la usano), `HierarchyCycleException`,
  `AmbiguousLabelException`, `AmbiguousMappingException`, `VersionConflictException` (versione non
  corrispondente), `InvalidDefinitionException` (input non valido). Tutte estendono `DictmanException`. Nella web diventano Problem Details 400/404/409.
- **Cancellazioni a cascata**: cancellare una voce usata da una corrispondenza di transcodifica è vietato
  (`EntryInUseException`) finché la corrispondenza esiste; la cancellazione di un dizionario è vietata se è `source` o
  `target` di una mappatura o `parentDictionary` di un altro dizionario.
- **Bean Validation**: annotazione `@DictionaryCode("order.status")` su campi dei DTO, validata con `isValid`.
- **Eventi**: dopo il commit si pubblica `DictionaryChangedEvent(target, code, tenant, revision, change)`
  (`target` = dizionario o mappatura) come evento
  Spring, utilizzabile anche da Spring Modulith nelle applicazioni che lo usano (come open-devtrack).

### 4. Cache

**Unità di cache: l'intero dizionario**, come `DictionarySnapshot` immutabile (mappa codice → voce, indice
descrizione → codice per lingua, `revision`). Ipotesi: i dizionari sono piccoli (fino a qualche decina di migliaia di
voci). Così una lettura non va mai sul database per voce e l'invalidazione è per dizionario.

**SPI**

```java
public interface DictionaryCache {
    <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader); // single-flight
    void evict(CacheKey key, long revision);        // scarta le copie con revision < quella data
    void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision); // dopo una scrittura globale
    Map<CacheKey, Long> cachedRevisions();          // per il controllo periodico delle revisioni
    void clear();
}
// CacheKey = (kind: DICTIONARY | MAPPING, tenant | null, code)
// Snapshot = DictionarySnapshot | MappingSnapshot, con globalRevision, tenantRevision e revision() = max delle due
```

Lo snapshot di un tenant contiene già la vista fusa (globali + sovrascritture), così la lettura non fa lavoro in più.
Una scrittura globale invalida le viste di **tutti** i tenant per quel dizionario (`evictAllTenants`); una scrittura
di un tenant invalida solo la sua. Le gerarchie tra dizionari leggono lo snapshot del dizionario padre: nessuna
dipendenza tra voci di cache diverse da invalidare insieme.

Ogni provider è un'implementazione di `DictionaryCache` registrata dall'auto-configurazione se il suo jar è presente
e `dictman.cache.type` lo seleziona. Un'applicazione può anche dichiarare un proprio bean `DictionaryCache`
(`@ConditionalOnMissingBean`).

**Provider**

| `dictman.cache.type` | Dove | Uso |
|---|---|---|
| `none` | nessuna cache | test, debug |
| `local` (default) | Caffeine in memoria | un nodo, oppure più nodi con `dictman.cache.invalidation` |
| `redis` | Redis + near cache Caffeine | più nodi; Redis già presente nello stack di authz-library |
| `spring` | qualsiasi `CacheManager` di Spring | adattatore per provider non previsti (Infinispan, JCache, …), senza garanzie di revisione |

**Invalidazione**

1. La scrittura, nella stessa transazione, prende un nuovo valore da `dictman_revision_seq` e lo salva come revisione
   globale (scrittura globale) o del tenant.
2. Dopo il commit (`TransactionSynchronization.afterCommit`) il nodo chiama `evict(key, newRevision)` (o
   `evictAllTenants` per una scrittura globale) e pubblica il messaggio `{origin, kind, code, tenant, revision}`, con
   `tenant = null` per una scrittura globale.
3. Gli altri nodi ricevono il messaggio e scartano le copie locali più vecchie.
4. Trasporto del messaggio, `dictman.cache.invalidation`: `none`, `redis` (pub/sub, canale
   `dictman:invalidation`), `postgres` (`LISTEN/NOTIFY`, nessuna infrastruttura in più) o `auto` (quello del provider).
5. **Rete di sicurezza**: TTL (`dictman.cache.ttl`, default 1h) e, a intervalli, un confronto leggero delle `revision`
   in cache con quelle del database (`dictman.cache.revision-check`, default 1m), che copre messaggi persi durante una
   disconnessione.

**Protezione dalle copie vecchie.** Un nodo che ha iniziato a caricare prima di una scrittura può finire dopo
l'invalidazione: ogni cache tiene un «pavimento» di revisione per chiave e uno globale per dizionario
(`RevisionFloors`) e non serve né conserva snapshot sotto il pavimento.

**Redis in dettaglio.** Hash `dictman:{d|m}:{code}:{tenant|~}` con campi `rev`, `grev`, `data` (snapshot in JSON,
Jackson) e `floor`; stringa `dictman:floor:{d|m}:{code}` con il pavimento globale. Gli script Lua accettano uno
snapshot solo se non è sotto i pavimenti né più vecchio della copia presente: un nodo lento non può rimettere in cache
una versione vecchia dopo un'invalidazione. Davanti a Redis c'è una near cache Caffeine, svuotata dai messaggi pub/sub. Se Redis non risponde,
le letture cadono sul database (con log), non falliscono. `evictAllTenants` cancella le chiavi con `SCAN`
sul prefisso `dictman:{kind}:{code}:` (mai `KEYS`); il numero di tenant per dizionario è piccolo rispetto al resto.

**Metriche**: non nella v1 (decisione del 13 dicembre 2026); da pianificare per la release successiva insieme a un
health indicator per il provider distribuito.

### 5. Auto-configurazione e proprietà

`DictmanAutoConfiguration` (dopo `DataSourceAutoConfiguration` e `DataRedisAutoConfiguration`) registra store,
migratore, cache, `Dictionaries` e `DictionaryAdmin`. Le configurazioni dei provider sono classi separate,
condizionate da `@ConditionalOnClass` e `@ConditionalOnProperty("dictman.cache.type")`.

```yaml
dictman:
  schema: dictman                 # vuoto: schema predefinito della connessione
  flyway:
    enabled: true
    locations: classpath:db/dictman/migration
    table: dictman_schema_history
  tenant:
    mode: none                    # none | overlay (D4)
  i18n:
    use-request-locale: false
  cache:
    type: local                   # none | local | redis | spring
    ttl: 1h
    max-dictionaries: 1000        # near cache / local
    invalidation: auto            # none | redis | postgres | auto
    revision-check: 1m
    redis:
      key-prefix: "dictman:"
      channel: "dictman:invalidation"
    spring:
      cache-name: dictman
  web:
    enabled: false
    base-path: /api/v1/dictionaries
    mappings-path: /api/v1/mappings
    tenant-header: ""             # es. X-Tenant-Id; vuoto: tenant solo da TenantResolver
    read-permission: ""           # vuoto: lettura aperta a chi è autenticato
    write-permission: dictman.admin
```

### 6. API REST (modulo `dictman-web`, nella v1, attivato da `dictman.web.enabled`)

- `GET /api/v1/dictionaries`, `GET /{dictionary}`, `GET /{dictionary}/entries?active=&at=&lang=&parent=`
- `GET /{dictionary}/entries/{code}`, `GET /{dictionary}/entries/{code}/children`,
  `GET /{dictionary}/entries/{code}/ancestors`
- `GET /{dictionary}/decode/{code}?lang=`, `GET /{dictionary}/encode?label=&lang=`
- `POST /`, `PUT /{dictionary}`, `DELETE /{dictionary}`
- `POST /{dictionary}/entries`, `PUT /{dictionary}/entries/{code}`, `DELETE /{dictionary}/entries/{code}`,
  `POST /{dictionary}/entries:import`
- Transcodifica: `GET /api/v1/mappings`, `GET /mappings/{mapping}`, `GET /mappings/{mapping}/translate/{code}`,
  `GET /mappings/{mapping}/reverse/{code}`, `POST /mappings`, `DELETE /mappings/{mapping}`,
  `PUT /mappings/{mapping}/entries/{sourceCode}`, `DELETE /mappings/{mapping}/entries/{sourceCode}`,
  `POST /mappings/{mapping}/entries:import`
- Tenant: dal `TenantResolver`; se `tenant-header` è impostato l'header lo sovrascrive (solo per chi ha il permesso
  di scrittura, per non permettere di leggere i dati di un altro tenant cambiando un header).
- Optimistic locking con `ETag`/`If-Match`; errori come Problem Details (RFC 9457).
- Permessi: SPI `DictmanAccessPolicy`. Con Spring Security il default controlla le authority (authz-library espone
  così i permessi RBAC): `read-permission` per leggere (vuoto: basta essere autenticati), `write-permission` per
  scrivere. Senza Spring Security e senza un bean dell'applicazione l'API è in sola lettura.
- Con `tenant-header` impostato, il valore `-` seleziona le righe globali.

## Ipotesi

- I1. I dizionari sono piccoli e letti molto più spesso di quanto vengano scritti: si mette in cache il dizionario
  intero.
- I2. Lo store è solo PostgreSQL, come in authz-library; nessuna astrazione per altri database nella prima versione.
- I3. Una cancellazione è fisica, ma una voce si può rendere `active = false` per conservare la decodifica dei dati
  storici; l'audit registra comunque ogni modifica.
- I4. La libreria non crea sicurezza propria: protezione delle API delegata all'applicazione o ad authz-library.
- I5. Il progetto sarà pubblicato come open source con le regole di open-devtrack (codice e documenti in inglese).

## Decisioni prese (13 dicembre 2026)

- **D1. Codifica/decodifica e transcodifica**: la v1 copre sia le tabelle di lookup codice ↔ descrizione sia la
  transcodifica tra sistemi con le mappature (`mapping`, `mapping_entry`) descritte nel modello dati.
- **D2. Store**: solo PostgreSQL (I2), confermato. Lo store resta dietro l'SPI interna `DictionaryStore`, ma non è
  un punto di estensione pubblico nella v1.
- **D3. Provider distribuito**: Redis (con near cache Caffeine). Nessun modulo Hazelcast nella v1.
- **D4. Multi-tenant**: dizionari globali con sovrascritture per tenant a livello di voce e di corrispondenza
  (`dictman.tenant.mode: overlay`), tenant corrente dall'SPI `TenantResolver`.
- **D5. Modello**: descrizioni multilingua, validità temporale e gerarchie di voci, tutte nella v1.
- **D6. API REST**: nella v1, modulo `dictman-web`, spento per default.
- **Rilascio**: solo GitHub Packages; nessuna pubblicazione su Maven Central nella v1.
- **authz-library**: nessun modulo di integrazione nella v1; il README mostra i bean `TenantResolver` e
  `AuditorResolver` costruiti sul `SessionContext`.
- **Metriche Micrometer**: tolte dalla v1, da ripianificare per la release successiva.

## Alternative considerate

- **Solo Spring Cache (`@Cacheable` + `CacheManager`)**: pluggabile gratis, ma senza invalidazione tra nodi per le
  cache locali, senza controllo delle revisioni e con cache per singola chiave invece che per dizionario. Resta come
  provider `spring`.
- **Cache per voce invece che per dizionario**: meno memoria per dizionari enormi, ma `entries()` e `encode()` diventano
  costosi e l'invalidazione più fine non serve con scritture rare.
- **Solo Redis, senza near cache**: più semplice ma ogni lettura costa un round-trip di rete; con la near cache le
  letture restano locali.
- **JPA/Hibernate con cache di secondo livello**: imporrebbe JPA alle applicazioni e non è in linea con authz-rbac,
  che usa `JdbcClient`.

## Conseguenze

- Le letture non toccano il database dopo il primo caricamento; una scrittura è visibile su tutti i nodi entro il tempo
  di consegna del messaggio, al peggio entro `revision-check`.
- Aggiungere un provider significa implementare `DictionaryCache` in un modulo nuovo, senza toccare il core.
- La prima versione dipende da PostgreSQL; Redis serve solo con `cache.type: redis` o `invalidation: redis`.
- Sovrascritture per tenant, gerarchie e mappature aumentano le regole di integrità da controllare in scrittura
  (padri esistenti, assenza di cicli, voci usate da mappature): vanno coperte da test di integrazione su PostgreSQL
  reale.
- Il messaggio di invalidazione di una scrittura globale fa ricaricare a tutti i nodi le viste di tutti i tenant di quel
  dizionario: accettabile con scritture globali rare.
