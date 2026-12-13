# dictman: project rules

dictman is an open-source set of Spring Boot libraries for code/description dictionaries and code translation, with
a pluggable distributed cache. What it does: [README.md](README.md). Status and next steps: [HANDOFF.md](HANDOFF.md).
Decisions: ADRs in [docs/](docs/).

## 1. Way of working

- **Do what was asked.** An unrequested change (a refactoring, a new dependency, a change in behaviour) is proposed
  first and waits for approval. Problems found along the way are reported separately.
- **Look at the code first.** Behaviour, defaults and names are checked in the sources before writing about them.
- **Decisions are ADRs** in `docs/adr-NN-*.md`. A proposed ADR is not applied until it is accepted.
- **Report outcomes faithfully.** If a test fails or was skipped (e.g. no Docker), say so.

## 2. Library rules

- Stack aligned with authz-library, except the Spring Boot line: Java 25, Spring Boot 4.2.x parent (authz-library is
  on 4.1.x), `JdbcClient` (no JPA), private Flyway instance with its own history table, `@ConfigurationProperties` records with `@DefaultValue`, one auto-configuration
  per module, beans replaceable with `@ConditionalOnMissingBean`.
- `dictman-core` depends on no web, database or Redis library: those belong to their modules.
- Integrity rules (parents, cycles, references, tenants) live in `DefaultDictionaryAdmin`, not in the stores, so
  they are tested once by `DictmanContractTest` on every store.
- Every behaviour of a store is covered by `DictmanContractTest` (core test-jar), run on the in-memory store and on
  PostgreSQL.
- Revisions come from one sequence and only grow; a cache must never serve a snapshot older than an eviction.

## 3. Languages

Everything in the repository is in English (code, comments, tests, documentation, commit messages, log and Problem
titles). The draft documents in `docs/` written in Italian for the initial discussion are translated before the
first release.

## 4. Commits and history

- Conventional Commits in English with a scope when it helps: `feat(core): …`, `fix(jdbc): …`, `docs(adr): …`.
- Commits are in the repository author's name only: **no trailers** (`Co-Authored-By`, automatic `Signed-off-by`),
  and no references to tools used to write code or text.
- Tests and documentation updated in the same commit as the change; `CHANGELOG.md` `[Unreleased]` written by hand.
- Never commit secrets, tokens or `.env` files.
- Licence: MPL-2.0.

## 5. Formatting

`.editorconfig`: UTF-8, LF, two spaces (four in Java and XML), final newline. New code looks like the code around it.
