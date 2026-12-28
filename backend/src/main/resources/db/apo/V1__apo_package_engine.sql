-- =====================================================================================================================
-- PARIVESH APO rule-based activity filtering, progress synchronisation and Package 1 / Package 2 generation
-- MySQL 8 (InnoDB, utf8mb4). Generated from the JPA mappings in in.gov.campa.monitoring.jpa.apo (MySQLDialect).
--
-- The application creates/updates these tables itself (spring.jpa.hibernate.ddl-auto=update) and installs the foreign
-- keys on start-up (ApoSchemaInstaller). Use this script when schema changes must be reviewed / applied by a DBA
-- (set DB_DDL=validate in that case). Indexes and unique keys are part of the table section; foreign keys are last.
--
-- Key constraints:
--   progress_activities.uq_progress_external_id   one row per PARIVESH activity line (activity_list[].id) -> no duplicates
--   package_activities.uq_package_activity        one mapping per (package, progress activity)
--   package_generation_jobs.uq_generation_idempotency  sha256(state|FY|rule version|policy version|data watermark)
--   rule_combinations.uq_rule_combination_active  at most one ACTIVE rule per 4-field key (active_marker=1, NULL if retired)
--   progress_sync_status (PK state_id)            per-state queue row + lease = state-level sync lock
-- =====================================================================================================================
create table if not exists activity_master (
    active bit not null,
    id integer not null,
    created_at datetime(6),
    name varchar(200) not null,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists activity_type_master (
    active bit not null,
    created_at datetime(6),
    id bigint not null auto_increment,
    name varchar(500) not null,
    normalized_name varchar(500) not null,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists activity_type_placements (
    sub_activity_id integer not null,
    work_type_id integer not null,
    activity_type_id bigint not null,
    created_at datetime(6),
    id bigint not null auto_increment,
    parivesh_activity_id bigint,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists excluded_activity_combinations (
    active bit not null,
    activity_id integer,
    is_protected bit not null,
    sub_activity_id integer,
    work_type_id integer,
    activity_type_id bigint,
    created_at datetime(6),
    created_by bigint,
    created_in_version_id bigint not null,
    id bigint not null auto_increment,
    retired_at datetime(6),
    retired_by bigint,
    retired_in_version_id bigint,
    approval_reference varchar(200) not null,
    retired_approval_reference varchar(200),
    reason varchar(1000) not null,
    retired_reason varchar(1000),
    primary key (id)
) engine=InnoDB;

create table if not exists package_activities (
    activity_age_at_generation integer not null,
    in_sample boolean default true not null,
    progress_row_version integer,
    created_at datetime(6),
    id bigint not null auto_increment,
    package_id bigint not null,
    progress_activity_id bigint not null,
    rule_combination_id bigint,
    work_category varchar(20) not null,
    primary key (id)
) engine=InnoDB;

create table if not exists package_generation_audit (
    actor_user_id bigint,
    created_at datetime(6),
    id bigint not null auto_increment,
    job_id bigint,
    package_id bigint,
    event varchar(40) not null,
    detail varchar(2000),
    primary key (id)
) engine=InnoDB;

create table if not exists package_generation_jobs (
    attempts integer not null,
    stale_data bit not null,
    state_id integer not null,
    checkpoint_progress_id bigint,
    created_at datetime(6),
    data_watermark_run_id bigint,
    sample_percent int not null default 100,
    finished_at datetime(6),
    id bigint not null auto_increment,
    lease_until datetime(6),
    max_progress_id bigint,
    next_attempt_at datetime(6),
    package1count bigint not null,
    package2count bigint not null,
    policy_version_id bigint,
    requested_by bigint,
    rule_version_id bigint,
    started_at datetime(6),
    updated_at datetime(6),
    reference_financial_year varchar(9) not null,
    phase varchar(40),
    idempotency_key varchar(64) not null,
    client_request_key varchar(100),
    lease_owner varchar(120),
    error varchar(2000),
    status enum ('COMPLETED','FAILED','PENDING','RUNNING') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists package_policy_versions (
    created_at datetime(6),
    created_by bigint,
    id bigint not null auto_increment,
    description varchar(1000),
    primary key (id)
) engine=InnoDB;

create table if not exists package_year_policies (
    age_from integer not null,
    age_to integer,
    id bigint not null auto_increment,
    policy_version_id bigint not null,
    package_type enum ('PACKAGE_1','PACKAGE_2') not null,
    work_category enum ('CIVIL_OTHER','PLANTATION') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists packages (
    state_id integer not null,
    activity_count bigint not null,
    eligible_count bigint default 0 not null,
    sample_percent integer default 100 not null,
    civil_other_count bigint not null,
    completed_at datetime(6),
    created_at datetime(6),
    generation_job_id bigint not null,
    id bigint not null auto_increment,
    plantation_count bigint not null,
    policy_version_id bigint not null,
    rule_version_id bigint not null,
    reference_financial_year varchar(9) not null,
    package_name varchar(200) not null,
    package_type enum ('PACKAGE_1','PACKAGE_2') not null,
    status enum ('COMPLETED','FAILED','GENERATING') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists progress_activities (
    activity_carried_out_ha decimal(20,4),
    activity_id integer not null,
    approved_physical_ha decimal(20,4),
    costing decimal(20,2),
    div_id integer,
    fund_national_campa decimal(20,2),
    original_fy_start integer not null,
    quantity decimal(20,4),
    row_version integer not null,
    state_id integer not null,
    sub_activity_id integer not null,
    utilised_fund decimal(20,2),
    work_type_id integer not null,
    activity_type_id bigint not null,
    created_at datetime(6),
    external_progress_id bigint not null,
    id bigint not null auto_increment,
    last_seen_run_id bigint,
    last_synced_at datetime(6),
    matched_rule_combination_id bigint,
    source_updated_at datetime(6),
    updated_at datetime(6),
    work_id bigint not null,
    original_financial_year varchar(9) not null,
    work_category varchar(20) not null,
    work_code varchar(60),
    content_hash varchar(64) not null,
    division_name varchar(200),
    activity_name varchar(500),
    source_status enum ('ACTIVE','STALE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists progress_activity_versions (
    activity_carried_out_ha decimal(20,4),
    activity_id integer,
    approved_physical_ha decimal(20,4),
    costing decimal(20,2),
    fund_national_campa decimal(20,2),
    quantity decimal(20,4),
    row_version integer not null,
    sub_activity_id integer,
    utilised_fund decimal(20,2),
    work_type_id integer,
    activity_type_id bigint,
    archived_at datetime(6),
    id bigint not null auto_increment,
    progress_activity_id bigint not null,
    replaced_by_run_id bigint,
    original_financial_year varchar(9),
    work_category varchar(20),
    content_hash varchar(64),
    primary key (id)
) engine=InnoDB;

create table if not exists progress_sync_runs (
    state_id integer not null,
    batches bigint not null,
    excluded_by_marker bigint not null,
    excluded_by_rule bigint not null,
    finished_at datetime(6),
    id bigint not null auto_increment,
    inserted bigint not null,
    marked_missing bigint not null,
    matched bigint not null,
    not_matched bigint not null,
    records_read bigint not null,
    rule_version_id bigint not null,
    skipped_invalid bigint not null,
    skipped_missing_id bigint not null,
    started_at datetime(6),
    unchanged bigint not null,
    updated bigint not null,
    works_read bigint not null,
    status varchar(12) not null,
    trigger_type varchar(30),
    worker_id varchar(120),
    error varchar(2000),
    primary key (id)
) engine=InnoDB;

create table if not exists progress_sync_status (
    attempts integer not null,
    resync_required bit not null,
    state_id integer not null,
    last_run_id bigint,
    last_success_at datetime(6),
    last_success_rule_version_id bigint,
    last_success_run_id bigint,
    lease_until datetime(6),
    next_attempt_at datetime(6),
    requested_at datetime(6),
    requested_by bigint,
    updated_at datetime(6),
    trigger_type varchar(30),
    lease_owner varchar(120),
    last_error varchar(2000),
    status enum ('COMPLETED','FAILED','PENDING','RUNNING'),
    primary key (state_id)
) engine=InnoDB;

create table if not exists reference_classification_mappings (
    id bigint not null auto_increment,
    rule_group_id bigint,
    updated_at datetime(6),
    work_category varchar(20),
    reference_code varchar(40) not null,
    section varchar(300) not null,
    title varchar(500) not null,
    reason varchar(2000),
    reference_payload TEXT,
    resolved_combinations TEXT,
    status enum ('EXCLUDED','NEEDS_CATEGORY','PARTIAL','RESOLVED','UNRESOLVED') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists rule_combinations (
    active_marker tinyint,
    activity_id integer not null,
    is_active bit not null,
    sub_activity_id integer not null,
    work_type_id integer not null,
    activity_type_id bigint not null,
    created_at datetime(6),
    id bigint not null auto_increment,
    retired_at datetime(6),
    retired_in_version_id bigint,
    rule_group_id bigint not null,
    rule_version_id bigint not null,
    work_category enum ('CIVIL_OTHER','PLANTATION') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists rule_groups (
    active bit not null,
    created_at datetime(6),
    created_by bigint,
    deactivated_in_version_id bigint,
    id bigint not null auto_increment,
    updated_at datetime(6),
    updated_by bigint,
    version bigint,
    reference_code varchar(40),
    name varchar(200) not null,
    description varchar(1000),
    primary key (id)
) engine=InnoDB;

create table if not exists rule_versions (
    combinations_added integer not null,
    combinations_retired integer not null,
    requires_resync bit not null,
    created_at datetime(6),
    created_by bigint,
    id bigint not null auto_increment,
    rule_group_id bigint,
    reason varchar(1000),
    change_type enum ('ACTIVATE','BOOTSTRAP','CREATE','DEACTIVATE','EXCLUSION_ADD','EXCLUSION_RETIRE','UPDATE') not null,
    detail TEXT,
    primary key (id)
) engine=InnoDB;

create table if not exists sub_activity_master (
    active bit not null,
    activity_id integer not null,
    id integer not null,
    created_at datetime(6),
    name varchar(300) not null,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists sub_activity_work_types (
    sub_activity_id integer not null,
    work_type_id integer not null,
    created_at datetime(6),
    id bigint not null auto_increment,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

create table if not exists work_type_master (
    active bit not null,
    id integer not null,
    created_at datetime(6),
    name varchar(300) not null,
    source enum ('DISCOVERED','MANUAL','TREE') not null,
    primary key (id)
) engine=InnoDB;

alter table activity_type_master 
   add constraint uq_activity_type_normalized unique (normalized_name);

create index ix_placement_sub_wt 
   on activity_type_placements (sub_activity_id, work_type_id);

alter table activity_type_placements 
   add constraint uq_activity_type_placement unique (activity_type_id, sub_activity_id, work_type_id);

create index ix_package_activity_progress 
   on package_activities (progress_activity_id);

alter table package_activities 
   add constraint uq_package_activity unique (package_id, progress_activity_id);

create index ix_generation_audit_job 
   on package_generation_audit (job_id, id);

create index ix_generation_claim 
   on package_generation_jobs (status, next_attempt_at);

create index ix_generation_state 
   on package_generation_jobs (state_id, reference_financial_year, id);

alter table package_generation_jobs 
   add constraint uq_generation_idempotency unique (idempotency_key);

alter table package_generation_jobs 
   add constraint uq_generation_client_key unique (client_request_key);

create index ix_year_policy_version 
   on package_year_policies (policy_version_id, work_category, package_type);

create index ix_package_state_fy 
   on packages (state_id, reference_financial_year, package_type);

alter table packages 
   add constraint uq_package_job_type unique (generation_job_id, package_type);

create index ix_progress_classification 
   on progress_activities (state_id, sub_activity_id, work_type_id, activity_type_id, activity_id, original_fy_start);

create index ix_progress_state_id 
   on progress_activities (state_id, id);

create index ix_progress_state_seen 
   on progress_activities (state_id, last_seen_run_id);

alter table progress_activities 
   add constraint uq_progress_external_id unique (external_progress_id);

alter table progress_activity_versions 
   add constraint uq_progress_version unique (progress_activity_id, row_version);

create index ix_sync_run_state 
   on progress_sync_runs (state_id, id);

create index ix_sync_status_claim 
   on progress_sync_status (status, next_attempt_at);

alter table reference_classification_mappings 
   add constraint uq_reference_code unique (reference_code);

create index ix_rule_combination_group 
   on rule_combinations (rule_group_id, is_active);

create index ix_rule_combination_match 
   on rule_combinations (sub_activity_id, work_type_id, activity_type_id, activity_id, rule_version_id);

alter table rule_combinations 
   add constraint uq_rule_combination_active unique (activity_id, sub_activity_id, work_type_id, activity_type_id, active_marker);

alter table rule_groups 
   add constraint uq_rule_group_name unique (name);

create index ix_sub_activity_parent 
   on sub_activity_master (activity_id);

alter table sub_activity_work_types 
   add constraint uq_sub_activity_work_type unique (sub_activity_id, work_type_id);

-- ----------------------------------------------------------------- foreign keys
alter table sub_activity_master add constraint fk_sub_activity_activity foreign key (activity_id) references activity_master (id);
alter table sub_activity_work_types add constraint fk_sawt_sub_activity foreign key (sub_activity_id) references sub_activity_master (id);
alter table sub_activity_work_types add constraint fk_sawt_work_type foreign key (work_type_id) references work_type_master (id);
alter table activity_type_placements add constraint fk_placement_activity_type foreign key (activity_type_id) references activity_type_master (id);
alter table activity_type_placements add constraint fk_placement_sub_activity foreign key (sub_activity_id) references sub_activity_master (id);
alter table activity_type_placements add constraint fk_placement_work_type foreign key (work_type_id) references work_type_master (id);
alter table rule_combinations add constraint fk_rc_group foreign key (rule_group_id) references rule_groups (id);
alter table rule_combinations add constraint fk_rc_version foreign key (rule_version_id) references rule_versions (id);
alter table rule_combinations add constraint fk_rc_retired_version foreign key (retired_in_version_id) references rule_versions (id);
alter table rule_combinations add constraint fk_rc_activity foreign key (activity_id) references activity_master (id);
alter table rule_combinations add constraint fk_rc_sub_activity foreign key (sub_activity_id) references sub_activity_master (id);
alter table rule_combinations add constraint fk_rc_work_type foreign key (work_type_id) references work_type_master (id);
alter table rule_combinations add constraint fk_rc_activity_type foreign key (activity_type_id) references activity_type_master (id);
alter table excluded_activity_combinations add constraint fk_ex_created_version foreign key (created_in_version_id) references rule_versions (id);
alter table excluded_activity_combinations add constraint fk_ex_retired_version foreign key (retired_in_version_id) references rule_versions (id);
alter table excluded_activity_combinations add constraint fk_ex_activity foreign key (activity_id) references activity_master (id);
alter table excluded_activity_combinations add constraint fk_ex_sub_activity foreign key (sub_activity_id) references sub_activity_master (id);
alter table excluded_activity_combinations add constraint fk_ex_work_type foreign key (work_type_id) references work_type_master (id);
alter table excluded_activity_combinations add constraint fk_ex_activity_type foreign key (activity_type_id) references activity_type_master (id);
alter table package_year_policies add constraint fk_policy_version foreign key (policy_version_id) references package_policy_versions (id);
alter table progress_activities add constraint fk_pa_activity foreign key (activity_id) references activity_master (id);
alter table progress_activities add constraint fk_pa_sub_activity foreign key (sub_activity_id) references sub_activity_master (id);
alter table progress_activities add constraint fk_pa_work_type foreign key (work_type_id) references work_type_master (id);
alter table progress_activities add constraint fk_pa_activity_type foreign key (activity_type_id) references activity_type_master (id);
alter table progress_activities add constraint fk_pa_rule_combination foreign key (matched_rule_combination_id) references rule_combinations (id);
alter table progress_activity_versions add constraint fk_pav_progress foreign key (progress_activity_id) references progress_activities (id);
alter table packages add constraint fk_pkg_job foreign key (generation_job_id) references package_generation_jobs (id);
alter table packages add constraint fk_pkg_rule_version foreign key (rule_version_id) references rule_versions (id);
alter table packages add constraint fk_pkg_policy_version foreign key (policy_version_id) references package_policy_versions (id);
alter table package_activities add constraint fk_pkga_package foreign key (package_id) references packages (id);
alter table package_activities add constraint fk_pkga_progress foreign key (progress_activity_id) references progress_activities (id);
alter table package_activities add constraint fk_pkga_rule_combination foreign key (rule_combination_id) references rule_combinations (id);
alter table package_generation_jobs add constraint fk_job_rule_version foreign key (rule_version_id) references rule_versions (id);
alter table package_generation_jobs add constraint fk_job_policy_version foreign key (policy_version_id) references package_policy_versions (id);
alter table package_generation_audit add constraint fk_audit_job foreign key (job_id) references package_generation_jobs (id);
alter table package_generation_audit add constraint fk_audit_package foreign key (package_id) references packages (id);
