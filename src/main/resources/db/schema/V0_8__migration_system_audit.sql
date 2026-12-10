create table if not exists migration_system_audit
(
    id          uuid        not null,
    created_at  timestamp   not null,
    created_by  varchar(64) not null,
    modified_at timestamp,
    modified_by varchar(64),
    constraint pk_migration_system_audit primary key (id)
)
;

create index if not exists idx_release_legacy_booking_id on release (legacy_booking_id);