alter table release_audit
    add constraint fk_release_audit_audit_revision foreign key (rev_id) references audit_revision (id)
;