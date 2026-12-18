alter table release
    rename constraint pk_release_person to fk_release_person;

alter table release
    rename constraint pk_release_reason to fk_release_reason;

alter table release
    rename constraint pk_release_status to fk_release_status;

drop index if exists idx_release_person_scheduled;
create unique index if not exists uq_release_person_scheduled on release (person_identifier) where status_code in ('PENDING', 'UNVERIFIED', 'VERIFIED');