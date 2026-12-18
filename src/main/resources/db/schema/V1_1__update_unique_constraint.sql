create extension if not exists btree_gist;

drop index if exists uq_release_person_scheduled;

alter table release
    add constraint uq_release_person_scheduled
        exclude using gist (person_identifier with =)
        where (status_code in ('PENDING', 'UNVERIFIED', 'VERIFIED'))
        deferrable initially deferred;