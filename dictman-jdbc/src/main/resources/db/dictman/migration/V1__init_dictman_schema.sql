-- dictman schema: dictionaries, entries with per-tenant overrides, code translation between dictionaries, audit.
-- Runs in the schema chosen by dictman.schema (search_path set by the private Flyway instance).

-- One sequence for every revision: each write takes a value greater than all the previous ones, also across the
-- deletion and re-creation of a dictionary, so the caches can compare revisions safely.
CREATE SEQUENCE dictman_revision_seq;

CREATE TABLE dictionary (
    id                   bigserial PRIMARY KEY,
    code                 varchar(64)  NOT NULL UNIQUE CHECK (code ~ '^[a-z][a-z0-9_.-]{0,63}$'),
    name                 varchar(200) NOT NULL,
    description          varchar(2000),
    parent_dictionary_id bigint REFERENCES dictionary (id),
    revision             bigint       NOT NULL,
    version              bigint       NOT NULL DEFAULT 0,
    created_at           timestamptz  NOT NULL,
    created_by           varchar(200),
    updated_at           timestamptz  NOT NULL,
    updated_by           varchar(200),
    CHECK (parent_dictionary_id IS NULL OR parent_dictionary_id <> id)
);

CREATE INDEX dictionary_parent_idx ON dictionary (parent_dictionary_id);

-- tenant NULL: global entry; otherwise an override (same code) or an entry of the tenant only
CREATE TABLE dictionary_entry (
    id            bigserial PRIMARY KEY,
    dictionary_id bigint       NOT NULL REFERENCES dictionary (id) ON DELETE CASCADE,
    tenant        varchar(100),
    code          varchar(100) NOT NULL CHECK (code ~ '^[A-Za-z0-9_][A-Za-z0-9_.:+-]{0,99}$'),
    label         varchar(500) NOT NULL,
    labels        jsonb        NOT NULL DEFAULT '{}',
    parent_code   varchar(100),
    attributes    jsonb        NOT NULL DEFAULT '{}',
    sort_order    integer      NOT NULL DEFAULT 0,
    active        boolean      NOT NULL DEFAULT true,
    valid_from    date,
    valid_to      date,
    version       bigint       NOT NULL DEFAULT 0,
    created_at    timestamptz  NOT NULL,
    created_by    varchar(200),
    updated_at    timestamptz  NOT NULL,
    updated_by    varchar(200),
    CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_from < valid_to)
);

CREATE UNIQUE INDEX dictionary_entry_code_uk ON dictionary_entry (dictionary_id, coalesce(tenant, ''), code);
CREATE INDEX dictionary_entry_parent_idx ON dictionary_entry (dictionary_id, parent_code) WHERE parent_code IS NOT NULL;
CREATE INDEX dictionary_entry_label_idx ON dictionary_entry (dictionary_id, lower(label));

CREATE TABLE dictionary_tenant_revision (
    dictionary_id bigint       NOT NULL REFERENCES dictionary (id) ON DELETE CASCADE,
    tenant        varchar(100) NOT NULL,
    revision      bigint       NOT NULL,
    PRIMARY KEY (dictionary_id, tenant)
);

CREATE TABLE mapping (
    id                   bigserial PRIMARY KEY,
    code                 varchar(64)  NOT NULL UNIQUE CHECK (code ~ '^[a-z][a-z0-9_.-]{0,63}$'),
    source_dictionary_id bigint       NOT NULL REFERENCES dictionary (id),
    target_dictionary_id bigint       NOT NULL REFERENCES dictionary (id),
    description          varchar(2000),
    revision             bigint       NOT NULL,
    version              bigint       NOT NULL DEFAULT 0,
    created_at           timestamptz  NOT NULL,
    created_by           varchar(200),
    updated_at           timestamptz  NOT NULL,
    updated_by           varchar(200),
    CHECK (source_dictionary_id <> target_dictionary_id)
);

CREATE INDEX mapping_source_idx ON mapping (source_dictionary_id);
CREATE INDEX mapping_target_idx ON mapping (target_dictionary_id);

-- A source code has at most one target per tenant; several sources may share a target
CREATE TABLE mapping_entry (
    id          bigserial PRIMARY KEY,
    mapping_id  bigint       NOT NULL REFERENCES mapping (id) ON DELETE CASCADE,
    tenant      varchar(100),
    source_code varchar(100) NOT NULL,
    target_code varchar(100) NOT NULL
);

CREATE UNIQUE INDEX mapping_entry_source_uk ON mapping_entry (mapping_id, coalesce(tenant, ''), source_code);
CREATE INDEX mapping_entry_target_idx ON mapping_entry (mapping_id, target_code);

CREATE TABLE mapping_tenant_revision (
    mapping_id bigint       NOT NULL REFERENCES mapping (id) ON DELETE CASCADE,
    tenant     varchar(100) NOT NULL,
    revision   bigint       NOT NULL,
    PRIMARY KEY (mapping_id, tenant)
);

CREATE TABLE dictman_audit (
    id          bigserial PRIMARY KEY,
    at          timestamptz  NOT NULL,
    actor       varchar(200),
    tenant      varchar(100),
    object_kind varchar(20)  NOT NULL,
    object_code varchar(200) NOT NULL,
    action      varchar(20)  NOT NULL,
    detail      jsonb        NOT NULL DEFAULT '{}'
);

CREATE INDEX dictman_audit_object_idx ON dictman_audit (object_kind, object_code, at);
