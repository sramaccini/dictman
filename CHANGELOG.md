# Changelog

All notable changes to this project are documented in this file.
The format is based on [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/) and the project follows
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- `dictman-core`: `Dictionaries` (decode, encode, lists, validity, hierarchies, code translation) and
  `DictionaryAdmin` (dictionaries, entries, mappings, imports) with integrity checks on parents, cycles and
  references; per-tenant overrides; localized descriptions; local Caffeine cache with revision floors; adapter on a
  Spring `CacheManager`; invalidation after commit and periodic revision check; `@DictionaryCode` constraint;
  Micrometer metrics of the local cache; auto-configuration.
- `dictman-jdbc`: PostgreSQL store with private Flyway migrations in the `dictman` schema, shared revision sequence,
  audit log, invalidation between nodes with `LISTEN/NOTIFY`.
- `dictman-cache-redis`: Redis cache with near cache and Lua scripts that refuse stale snapshots; invalidation with
  Redis pub/sub.
- `dictman-web`: REST API for dictionaries, entries and mappings with Problem Details, `ETag`/`If-Match` and a
  pluggable access policy (Spring Security authorities by default).
- `dictman-spring-boot-starter` and `examples/dictman-demo-app`.
