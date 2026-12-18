alter table release
    add column if not exists verified boolean
;

alter table release_audit
    add column if not exists verified boolean
;

alter table release
 alter column verified set not null
;

alter table release_audit
    alter column verified set not null
;