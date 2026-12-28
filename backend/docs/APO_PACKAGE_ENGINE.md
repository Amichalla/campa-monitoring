# APO Rule-Based Activity Filtering, PARIVESH Synchronisation and Package Generation

This module is part of the CAMPA Monitoring & Evaluation backend (Java 21, Spring Boot 3.5, Hibernate 6,
MySQL 8) and the Angular 22 frontend. It is implemented as a package inside the existing modular monolith.
There is no Redis, Kafka, message queue or extra service. All background work is backed by the database.

---

## 1. Architecture

```
            Angular  /apo/rules (rule builder)        /apo/packages (sync + generation)
                   |                                         |
REST  /api/classification  /api/rules  /api/package-policies  /api/progress  /api/packages
                   |                                         |
 ClassificationService  RuleService  PackagePolicyService  ProgressSyncService  PackageGenerationService
                   \                |                     |                    /
          engine (pure Java, no I/O): ClassificationNormalizer, ClassificationKey, RuleSnapshot (hash lookup),
          ExclusionMarkerDetector, FilterPipeline, FinancialYear, PackagePolicySet, PariveshProgressParser (streaming)
                   |                                         |
       JPA (config, masters, versions)            JdbcTemplate (bulk upsert, INSERT..SELECT, leases)
                                \                      /
                                         MySQL 8
                                            ^
             ApoJobWorker (bounded pool; polls the sync queue and generation jobs)
                                            |
                   HttpPariveshProgressClient (getProgresStateDetail, streamed)
```

The code follows the existing project layout:

| Layer | Package |
|---|---|
| Entities | `jpa.apo` |
| Repositories | `repository.apo` |
| Service interfaces | `service.apo` |
| Implementations | `serviceImpl.apo`, `.engine`, `.sync`, `.packaging` |
| REST controllers | `controller.apo` |
| DTOs | `dto.apo.ApoDtos` |
| Settings | `config.ApoProperties` (`app.apo.*`) |
| Enums | `constant.ApoEnums` |

JPA is used only for small object graphs: rules, masters, policies and jobs. Every high-volume path uses plain
JDBC with set-based SQL. That covers the progress upsert, package mapping, and job and lease transitions. The
code never creates an entity per progress record.

---

## 2. Mapping to the PARIVESH hierarchy

The mapping comes from the real `getProgresStateDetail` response (`seed/campa-works-sample.json`) and from the
PARIVESH CAMPA activity tree (`seed/campa-activity-tree.json`). No field was invented.

| Rule field | PARIVESH source | Examples |
|---|---|---|
| Activity | `work.major_id` / `main_name` | 11 Sec 6(a), 12 Rule 5(2), 13 Rule 5(3) |
| Sub-Activity | `work.majorhead_id` / `majorhead_name` | 16 CA, 17 ACA, 22 PCA, 23 CAT, 24 ANR, 25 AR, 901 IWMP |
| Work Type | `work.work_type` / `work_type_name` (stages and sub-work types) | 1 Pre plantation, 4 Plantation, 2 Post plantation, 16 Fencing of forest areas, 106 Forest road |
| Activity Type / Detail | `activity_list[].activity_name` | "Fencing", "Number of saplings planted and survival" |
| Record identity | `activity_list[].id` | unique activity-line id |
| Original FY | `activity_list[].fin_year` (falls back to `work.fin_year`) | "2025-2026" |

The API gives activity types no numeric id. They are resolved in two steps:

- `activity_type_master` holds each type once, keyed by its normalised name.
- `activity_type_placements` records where the type occurs in the tree (type × sub-activity × work type).

`ClassificationNormalizer` lower-cases the name, collapses whitespace and unifies punctuation. It never does
fuzzy matching.

The screenshot labels are mapped to the four API fields in `seed/apo-reference-classifications.json`, which is
loaded into `reference_classification_mappings`. Each reference row gets one of these statuses:

* `RESOLVED`: every combination was found in the API, and an active rule was seeded.
* `PARTIAL`: only the resolved sub-items became rules. The rest are listed for the administrator.
* `UNRESOLVED`: the label was not found unambiguously, so **no rule was created**.
* `NEEDS_CATEGORY`: the combination was resolved, but the reference gives no unambiguous category. This applies
  to CAT "plantation to check erosion". **No rule is created** until an administrator assigns a category.
* `EXCLUDED`: a "Not covered in APO" row. A protected exclusion is created instead of a rule.

Administrators review rows and apply them from the **Reference** tab
(`POST /api/rules/reference-mappings/{code}/apply`).

---

## 3. "Not covered in APO" exclusion

Exclusion always takes priority over inclusion. It is enforced at three layers:

1. **Explicit source marker.** `ExclusionMarkerDetector` scans the configured PARIVESH text fields
   (`app.apo.exclusion.fields`) for the configured markers (`app.apo.exclusion.markers`, default
   `not covered in apo`). A match rejects the record before any rule lookup. The data seen so far contains no
   such flag, so this layer is driven entirely by configuration.
2. **Protected combination exclusions** (`excluded_activity_combinations`).
   - A NULL column means "any value". A row therefore pins a complete classification path, for example
     sub-activity 31 (Voluntary Village Relocation) with any work type and any activity type.
   - Matching is by id, not by name. A valid activity that shares a name with an excluded one under a different
     group is not affected (test `sameActivityNameUnderDifferentGroupIsNotExcluded`).
3. **Generation SQL.** The package query re-checks `NOT EXISTS (excluded_activity_combinations …)`. A record that
   was stored before an exclusion was added never reaches a package.

How exclusions stay protected and auditable:

* Exclusion rows are never deleted. Retiring one sets `retired_in_version_id`.
* Retirement requires a reason and an approval reference, and is recorded in `rule_versions`.
* Rows with `protected_flag = true` can only be retired through the dedicated endpoint, which requires the
  NATIONAL role.
* A rule that overlaps an active exclusion is rejected on create and on update. The preview marks it `EXCLUDED`.

---

## 4. Database design

The full MySQL DDL is in `src/main/resources/db/apo/V1__apo_package_engine.sql`. In development, Hibernate
`ddl-auto=update` creates the same tables, and `ApoSchemaInstaller` adds the foreign keys Hibernate omits.

| Table | Purpose and key constraints |
|---|---|
| `activity_master`, `sub_activity_master`, `work_type_master` | PARIVESH ids are the primary keys |
| `sub_activity_work_types` | valid (sub-activity, work type) pairs. `uq(sub_activity_id, work_type_id)` |
| `activity_type_master` | `uq(normalized_name)` |
| `activity_type_placements` | where each activity type occurs. `uq(activity_type_id, sub_activity_id, work_type_id)` |
| `rule_groups` | administrator-named groups. `uq(name)` |
| `rule_versions` | append-only global version log: change type, actor, reason, `requires_resync` |
| `rule_combinations` | 4 ids, `work_category`, created `rule_version_id`, `retired_in_version_id`. `uq(4 ids, active_marker)` allows at most one active rule per combination system-wide |
| `excluded_activity_combinations` | nullable 4 ids, reason, approval reference, `protected_flag`, created and retired version |
| `reference_classification_mappings` | screenshot row → API combinations and status. `uq(reference_code)` |
| `package_policy_versions`, `package_year_policies` | immutable policy versions. Each row: category, package type, `age_from`, nullable `age_to` |
| `progress_activities` | master progress record. `uq(external_progress_id)`. Indexes `(state_id, id)` and the 4-field classification. Holds `content_hash`, `row_version` and `source_status` (ACTIVE / STALE) |
| `progress_activity_versions` | earlier snapshots of changed records. `uq(progress_activity_id, row_version)` |
| `progress_sync_status` | one row per state, acting as state lock, sync queue and freshness marker |
| `progress_sync_runs` | one row per sync attempt with counters: read, matched, excluded, not matching, inserted, updated, unchanged |
| `package_generation_jobs` | database-backed job queue. `uq(idempotency_key)`, `uq(client_request_key)`, lease columns |
| `packages` | one row per (job, package type). `uq(generation_job_id, package_type)`. Pins `rule_version_id` and `policy_version_id` |
| `package_activities` | the package mapping. `uq(package_id, progress_activity_id)`. Records age, category, matched rule and `progress_row_version` |
| `package_generation_audit` | step-by-step audit of each job |

States come from the application's existing states map (`ApoStates`). It uses the same ids as PARIVESH
`state_id`. A separate `states` table would create a second source of truth, so none was added.

### Snapshots vs. versioned records: both are needed

Historical packages must stay reproducible after PARIVESH changes a record. This is handled in four parts:

* `progress_activities` always holds the latest values, and the generator reads only this table.
* When a record's content hash changes, the old values are copied into `progress_activity_versions` and
  `row_version` is incremented. Copying only on change keeps that table small: unchanged records never create a
  version.
* `package_activities.progress_row_version` records exactly which version went into a package. A historical
  package is rebuilt by joining to that version, or to the current row when the version is unchanged.
* Rule versions and policy versions are immutable, and each package pins the ones it used. Package eligibility
  is never stored on the progress record; it is recalculated for each reference FY.

---

## 5. REST API

All endpoints require authentication. Write operations require the NATIONAL role (`ApoAccess`).
STATE_REVIEWER users can sync and generate only for their own state.

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/classification/states` | states known to the engine |
| GET | `/api/classification/activities` | activity master |
| GET | `/api/classification/sub-activities?activityIds=` | cascading list |
| GET | `/api/classification/work-types?subActivityIds=` | cascading list (valid pairs only) |
| GET | `/api/classification/activity-types?subActivityIds=&workTypeIds=` | cascading list (known placements only) |
| POST | `/api/rules/preview` | turns the multi-selects into structurally valid combinations, each with a status: `VALID`, `EXCLUDED`, `ALREADY_IN_GROUP` or `DUPLICATE_IN_OTHER_GROUP` |
| GET, POST | `/api/rules/groups` | list rule groups, or create one with explicit combinations |
| GET, PUT | `/api/rules/groups/{id}` | group detail, or replace its combination set (creates a new version) |
| POST | `/api/rules/groups/{id}/activate`, `/deactivate` | requires a reason |
| GET | `/api/rules/groups/{id}/versions`, `/api/rules/versions` | version history |
| GET, POST | `/api/rules/exclusions` | list exclusions, or add one (reason and approval reference) |
| POST | `/api/rules/exclusions/{id}/retire` | authorised retirement |
| GET | `/api/rules/reference-mappings` | screenshot mapping review |
| POST | `/api/rules/reference-mappings/{code}/apply` | turns a reviewed mapping into rules |
| GET | `/api/package-policies/current`, `/api/package-policies` | current policy version, or all versions |
| POST | `/api/package-policies` | new immutable policy version (validated: no overlaps, age ≥ 1) |
| POST | `/api/progress/sync/{stateId}` | queues a state sync (deduplicated) |
| GET | `/api/progress/sync-status[/{stateId}]`, `/api/progress/sync-runs/{stateId}` | status, freshness, counters |
| POST | `/api/packages/generate` (`Idempotency-Key` header) | `{stateId, referenceFinancialYear}` → a new or reused job |
| GET | `/api/packages/jobs[/{id}]`, `/api/packages/jobs/{id}/audit` | job status and audit |
| GET | `/api/packages`, `/api/packages/{id}`, `/api/packages/{id}/activities?page=&size=` | results (`size` defaults to 100, maximum 500) |

Example rule-creation request. The ids come from the classification endpoints, and the combinations are listed
explicitly rather than generated as a Cartesian product:

```json
{ "ruleGroupName": "Mandatory Fencing Activities", "description": "...",
  "combinations": [ { "activityId": 11, "subActivityId": 16, "workTypeId": 1, "activityTypeId": 42, "workCategory": "CIVIL_OTHER" } ] }
```

Errors use the existing `ApiError` envelope:

- 400 for validation errors;
- 403 for role or state access;
- 404 when an item doesn't exist;
- 409 for a duplicate active combination, an overlapping exclusion, or an edit to an inactive group.

---

## 6. Rule versioning and future rules

* **Version log.** Every change appends one `rule_versions` row. That includes create, update, activate,
  deactivate, exclusion add or retire, and applying a reference mapping.
* **No in-place updates.** A changed combination is retired in version N and a new one is created in version N.
  The rules in force at any version V are those with
  `rule_version_id <= V AND (retired_in_version_id IS NULL OR retired_in_version_id > V)`.
* **When a re-sync is needed.** `requires_resync = true` is set only when a version **adds coverage**: new
  combinations, or a group re-activated. Narrowing rules or changing a category needs no PARIVESH call, because
  the generator re-applies rules and categories in SQL at version V.
* **Detecting stale states.** `progress_sync_status.rule_version_id` records the version a state was last synced
  with. The state needs re-evaluation when
  `exists rule_versions where requires_resync and id > synced_version`.
* **Automatic re-sync** (`app.apo.sync.auto-resync-on-rule-change=true`):
  1. The rule service queues every previously synced state, with `trigger_type = RULE_CHANGE`.
  2. The worker fetches PARIVESH again. Records skipped earlier were never stored, so they can only come from
     the source.
  3. It applies the new rules and upserts the newly eligible records. Existing rows are reused through the
     unique external id.

  Test `newRuleTriggersResyncThatInsertsPreviouslySkippedRecord` covers this.

---

## 7. Synchronisation: filter first, insert later

```
claim progress_sync_status row for the state (conditional UPDATE + lease)       -- per-state lock
snapshot = RuleSnapshot.load(rules active @V, exclusions active @V, masters)      -- once per run
insert progress_sync_runs row
stream the PARIVESH response with a Jackson JsonParser (body never held in memory):
   for each work, for each activity_list line:
       rec = PariveshProgressParser.toRecord(work, line)
       if ExclusionMarkerDetector.matches(rec)  -> excluded++; continue
       key = ClassificationKey(activity, sub, workType, activityTypeId(normalised name))
       if snapshot.isExcluded(key)              -> excluded++; continue          -- exclusion before inclusion
       rule = snapshot.lookup(key)                                               -- HashMap, O(1)
       if rule == null                          -> notMatching++; continue       -- discarded, never written
       batch.put(rec.externalId, rec with rule.category)                         -- dedups repeats in a batch
       if batch.size == batchSize               -> flush(batch); clear; renew lease
flush(batch)
after a complete, successful stream: mark ACTIVE rows not seen in this run as STALE
complete: status = COMPLETED, rule_version_id = V, last_success_at, counters
```

Each `flush` (in `ProgressActivityJdbcDao`) issues a fixed number of statements per batch, never one per record:

1. `SELECT id, external_progress_id, content_hash … WHERE external_progress_id IN (:batch)`.
2. Rows whose hash is unchanged: one `UPDATE … SET last_seen_run_id, last_synced_at WHERE id IN (…)`.
3. Rows whose hash changed: snapshot the old version with
   `INSERT INTO progress_activity_versions … SELECT … NOT EXISTS`.
4. New and changed rows: one JDBC batch of `INSERT … ON DUPLICATE KEY UPDATE`, where
   `row_version = CASE WHEN content_hash <> VALUES(content_hash) THEN row_version + 1 ELSE row_version END`.
   This stays correct even if another writer inserts the same external id at the same moment.

PARIVESH has no pagination parameter, so the client requests the whole state and streams it. If PARIVESH
returns HTTP 500 for a large state, the client falls back to one call per financial year. Memory stays bounded
in both cases.

---

## 8. Financial-year age and package policies

`FinancialYear` parses `YYYY-YYYY` strictly: the end year must be the start year + 1.

`age = reference FY start year − original FY start year`

Insertion date, sync date and the server's calendar year play no part in the calculation.

Seeded policy version 1 (administrators can publish a new version through `/api/package-policies`):

| Category | PACKAGE_1 | PACKAGE_2 |
|---|---|---|
| PLANTATION | ages 1–3 | exactly ages 5, 7 and 10 (three rows: `[5,5]`, `[7,7]`, `[10,10]`) |
| CIVIL_OTHER | ages 1–2 | age 6 and above (`age_from = 6`, `age_to = NULL`), so age 5 is excluded |

Validation rejects:

- ranges that overlap within a category;
- an age below 1;
- `age_to < age_from`.

Since ranges can't overlap, a record falls into at most one package for a given reference FY.

---

## 9. Package generation

```
request(state, fy, Idempotency-Key):
   validate the state and FY; resolve the current rule version V and policy version P
   hash = sha256(state|fy|V|P|dataWatermark)
   return the existing job if any of these exists:
       the client key, the idempotency hash, or an equivalent resolved job
   otherwise insert a PENDING job (the unique keys guarantee exactly one job under a race)

worker.process(job):
   claim the lease (conditional UPDATE)
   if the state was never synced, is older than freshnessHours, or has a pending requires_resync version:
        queue a sync and defer the job (next_attempt_at); the UI shows "waiting for sync"
   watermark = last successful sync run; pin V, P and maxProgressId
   create the package rows PACKAGE_1 and PACKAGE_2                 -- uq(job, package_type)
   for each id chunk (from, to] up to maxProgressId:               -- generationChunk = 50 000 ids
        INSERT INTO package_activities … SELECT …                   -- one statement, own transaction
   record counts and audit rows; status = COMPLETED
```

The core statement is `PackageGenerationDao.INSERT_ELIGIBLE`. It runs entirely inside the database:

```sql
insert into package_activities (package_id, progress_activity_id, activity_age_at_generation, work_category,
  rule_combination_id, progress_row_version, created_at)
select pk.id, p.id, :refStart - p.original_fy_start, rc.work_category, rc.id, p.row_version, :now
from progress_activities p
join rule_combinations rc on <4-field equality> and <active at version :v>
join package_year_policies yp on yp.policy_version_id = :pv and yp.work_category = rc.work_category
     and <age between yp.age_from and yp.age_to (open-ended when NULL)>
join packages pk on pk.generation_job_id = :job and pk.package_type = yp.package_type
where p.state_id = :s and p.id > :from and p.id <= :to
  and p.source_status = 'ACTIVE' and p.original_fy_start < :refStart
  and not exists (<exclusion active at :v that covers p>)
  and not exists (select 1 from package_activities x where x.package_id = pk.id and x.progress_activity_id = p.id)
```

Three things prevent duplicate mappings:

- the unique key allows at most one active rule per combination;
- policy ranges cannot overlap;
- `NOT EXISTS` plus `uq(package_id, progress_activity_id)` block a second insert.

Each chunk is idempotent. If a worker crashes mid-job, the next worker resumes and safely re-runs chunks.

PARIVESH is not called just because the reference FY has moved on. Generation reuses the stored rows as long as
the state's last sync is fresh and no coverage-adding rule version is pending.

### 9.1 50% per activity type (sampling)

After all chunks are inserted, `finish()` keeps only `app.apo.sampling.percent` (default 50) of every activity type
in each package. For example, with 40 eligible Fencing records, 20 are kept.

- `package_activities` holds **all** eligible rows. Rows outside the sample have `in_sample = false`, so the audit
  trail and the eligible count (`packages.eligible_count`) are preserved.
- Per `activity_type_id` the draw keeps `ceil(n × pct / 100)` rows, so a type with a single record is never dropped.
- Order: round-robin over divisions (`row_number` per type + division), then a seeded hash of the record id. This
  spreads the sample over as many divisions as possible.
- The seed is the package id, so the draw is deterministic and a crashed `finish()` can safely re-run it.
- The percentage is stored on the job (`package_generation_jobs.sample_percent`) and is part of the idempotency key.
  Changing it creates a new generation instead of silently re-drawing an existing one.
- `activityCount`, `plantationCount`, `civilOtherCount` and `/api/packages/{id}/activities` only count or list the
  sampled rows.

### 9.2 Selection schedule from a generated package

A selection schedule (`/api/monitoring/schedules`) is created with `apoPackageId` instead of a package number and a
sample %:

- The package must be COMPLETED and belong to the schedule's State/UT.
- The package number (1/2) and the financial year are derived from the package. `samplePercent` is not used.
- On execution (on the date, or "Run now"), every work that has a sampled activity becomes a monitoring site; there
  is no second random draw. The legacy log-frame scope still applies to works known in the CAMPA works cache.
- `package_site.apo_activity_refs` stores the sampled PARIVESH activity-line ids. Only those activities of the
  work get site-activity rows; the work's other activity lines are not monitored.
- Everything after selection (assignment to the TPM&E entity, initiation, inspections) is the existing flow.
- Schedules created without `apoPackageId` keep the old random-selection behaviour.

### 9.3 Field work: distribution, log-frame forms, approval

1. **Initiate** (`POST /api/monitoring/packages/{id}/initiate`, facilitator). It is blocked until the facilitator has
   at least one active ground worker (GW). After the status change, `PackageFieldAssignment.distribute` runs in the
   same transaction.
2. **Equal distribution.** Each unassigned site goes, whole, to the least-loaded GW (by activity forms, then sites).
   Sites are processed largest first.
   - Candidates are the facilitator's GWs whose Division equals the site's division.
   - If the division has no GW, the facilitator's GWs in the same State are used.
   - `package_site.assigned_to_id/name` records the owner.
   - `POST /api/monitoring/packages/{id}/distribute` (UI action DISTRIBUTE) assigns any sites still left later.
3. **One form per activity.** Each package-site activity row gets an `Inspection` (status ASSIGNED, mode
   `TPME_PACKAGE`). The row is matched to the CAMPA activity master (sub-activity + work type + name). Its form is the
   log-frame form that National mapped to that activity (Activity Form Mapping).
   - If nothing is mapped yet, the form stays empty. It is bound automatically when the GW opens it after National
     maps it.
   - Mapping or unmapping an activity in Activity ↔ form mapping also updates every package row that is not yet
     completed. Untouched (ASSIGNED) forms switch to the newly mapped log-frame form.
   - One log-frame form per activity: a log frame mapped to an activity also applies to every other CAMPA activity
     with the same name (same work type preferred), in every sub-activity path (CA / ANR / AR …) and every package,
     unless that activity has its own mapping (`ActivityTreeService.effectiveLogframes`).
   - Submitting a form with nothing mapped is rejected.
   - Answers are pre-filled from the APO / PARIVESH line.
4. **GW fills on site → TL approves.** The inspection carries `teamLead = gw.teamLead`. The approver is the TL, or the
   facilitator if the GW has no TL. GWs see only their own sites; a TL sees the sites of their team.
   - When a GW's team lead changes (or was set after distribution), their not-yet-approved forms follow the new TL
     (`InspectionRepository.setTeamLead`; also re-applied once at startup).
   - The package page returns each activity form's `inspectionStatus` and `approverId` (one batched query). The TL gets a
     one-click **Approve** per activity, a per-work **Approve (n)**, and a "Waiting for my approval" filter.
5. **Visibility.** Only APPROVED inspections are listed for National/CEO (all), State (own State) and DFO (own
   division), in the **Monitored Activities** tab (`/inspections/approved`).

Measured on the dev dataset: initiating + distributing 1,210 sites / 1,660 forms to 2 GWs takes about 3.5 s. Source
lines are loaded in one batch, and form lookups are memoised per activity.

---

## 10. Concurrency and idempotency

| Risk | Control |
|---|---|
| Two syncs for the same state | `progress_sync_status` row plus a lease taken by conditional UPDATE. Queuing is a no-op while the state is PENDING or RUNNING |
| Duplicate progress rows | `uq(external_progress_id)` plus `ON DUPLICATE KEY UPDATE` |
| Duplicate jobs (double click, retry, two users) | `Idempotency-Key` → `uq(client_request_key)`. Semantic hash → `uq(idempotency_key)`. A lookup by the resolved tuple (state, FY, V, P, watermark) catches jobs whose watermark was only resolved after waiting for a sync |
| Duplicate packages | `uq(generation_job_id, package_type)` |
| Duplicate mappings | `uq(package_id, progress_activity_id)` plus `NOT EXISTS` |
| Two workers claiming one job | `UPDATE … WHERE id = ? AND (PENDING and due, or lease expired)`: exactly one worker updates the row |
| Global contention | none. Locks are per state row and per job row, so independent states run in parallel, up to `worker.threads` |

Test `concurrentRequestsAndWorkersDoNotDuplicate` sends parallel requests and runs parallel workers against one
state. It asserts there is one job, one package per type, and no duplicate mappings.

---

## 11. Background processing and recovery

`ApoJobWorker` runs when `app.apo.worker.enabled` is true. It polls every `pollMillis` and runs at most
`threads` sync and generation tasks at once on a bounded executor.

* **Statuses.** `PENDING → RUNNING → COMPLETED` or `FAILED`. A job waiting for a sync stays PENDING with a
  deferred `next_attempt_at`.
* **Retry.** Back-off is `retryBaseSeconds × 2^(attempt−1)`, with the exponent capped at 10. After
  `maxAttempts`, the job is FAILED and the error is kept.
* **Crash recovery.** A RUNNING row whose `lease_until` has passed can be claimed again (`leaseSeconds`). Long
  syncs renew their lease after every batch.
* **Failed re-sync.** If a required re-sync failed permanently and `allowStaleOnSyncFailure=true`, generation
  continues on the existing local data and the audit records a warning. Otherwise the job fails.
* **Audit.** Every step is written to `package_generation_audit`: the request, any sync wait, the pinned
  versions, counts per package, and completion or failure.

---

## 12. Performance

Notation, all per state:

| Symbol | Meaning |
|---|---|
| N | source records |
| M | matching records |
| R | active rule combinations |
| B | sync batch size |
| C | generation chunk size |

| Concern | Approach and cost |
|---|---|
| Sync memory | O(R + B): the rule hash map plus one batch. The streaming parser never holds the full response |
| Sync CPU | O(N) normalisation and hashing, with an O(1) lookup per record |
| Sync DB round-trips | O(M / B) select, upsert and touch statements. Non-matching records cost **no** database work |
| Generation memory | O(1) in the JVM. Only ids, counts and the displayed page are fetched |
| Generation DB | ⌈maxId / C⌉ `INSERT…SELECT` statements. Each is an index range scan on `(state_id, id)` with indexed joins to rules and policies |
| Package listing | paged (maximum 500 per page) over `uq(package_id, progress_activity_id)` |

Indexes:

* `progress_activities(state_id, id)`: generation chunks and the stale sweep.
* `progress_activities(activity_id, sub_activity_id, work_type_id, activity_type_id)`: rule joins.
* `rule_combinations` (4 fields + version), `package_activities(package_id, progress_activity_id)`.
* `package_generation_jobs(status, next_attempt_at)` and `(state_id, reference_financial_year, id)`.
* `progress_sync_status(status, next_attempt_at)`.

Batch sizing:

- `sync.batch-size = 500` keeps each upsert well under MySQL's `max_allowed_packet` and keeps each transaction
  short.
- `worker.generation-chunk = 50 000` ids limits the undo log per statement.
- Tune both after measuring on production-sized data.

If the rule count ever grows too large for memory (it is in the hundreds today), switch `FilterPipeline` to a
staging-table strategy:

1. Load each raw batch into a staging table.
2. Run `INSERT … SELECT … JOIN rule_combinations`.

The DAO boundary already isolates this change.

**Performance test plan.** No benchmark figures are claimed here.

1. Generate synthetic PARIVESH payloads of 10k, 100k, 1M and 10M lines with a configurable match ratio.
2. Serve them from a stub HTTP server.
3. Measure:
   - heap usage (JFR, GC logs);
   - sync duration;
   - statements per run (MySQL performance_schema);
   - generation time per chunk.
4. Check two things:
   - heap stays flat as N grows;
   - the statement count grows with M / B, not with N.

---

## 13. Frontend

**APO Activity Rules** (`/apo/rules`, NATIONAL role):

* Cascading multi-selects for Activity → Sub-Activity → Work Type → Activity Type, plus a category select.
* A server preview lists only structurally valid combinations, each with its status.
* Only VALID rows can be staged. Before saving, staged rows can be removed or given a different category.
* Groups can be edited, or activated and deactivated with a reason.
* Group history and global version history.
* **Exclusions** tab: protected badge; add or retire with an approval reference.
* **Reference** tab: review and apply screenshot mappings.

**APO Package Generation** (`/apo/packages`, NATIONAL, and STATE_REVIEWER for their own state):

* Select the state and reference FY; view the current policy table.
* Sync status with a "Sync now" button.
* Generate with an idempotency key, then poll job progress.
* Package 1 and Package 2 summary, paged activities with age and category, recent jobs, and an audit modal.

---

## 14. Configuration (`app.apo.*`)

| Key | Default | Meaning |
|---|---|---|
| `sync.batch-size` | 500 | matching records per bulk upsert |
| `sync.freshness-hours` | 24 | local data younger than this is reused. ≤ 0 disables the staleness check |
| `sync.auto-resync-on-rule-change` | true | queue synced states when a rule version adds coverage |
| `sync.allow-stale-on-sync-failure` | true | generate from local data if the required re-sync failed permanently |
| `sync.connect-timeout-seconds`, `sync.read-timeout-minutes` | 20, 5 | PARIVESH timeouts |
| `worker.enabled`, `worker.threads`, `worker.poll-millis` | true, 2, 2000 | worker settings |
| `worker.lease-seconds`, `worker.max-attempts`, `worker.retry-base-seconds` | 300, 3, 30 | retry and recovery |
| `worker.generation-chunk` | 50000 | id range per `INSERT…SELECT` |
| `exclusion.markers`, `exclusion.fields` | `not covered in apo`; PARIVESH text fields | explicit source marker |
| `bootstrap.*` | enabled; seed files | initial masters, reference rules, protected exclusions and policy v1 |
| `sampling.percent` (`APO_SAMPLE_PERCENT`) | 50 | share of each activity type kept in Package 1 / Package 2 |

---

## 15. Tests

The tests are in `ApoEngineTest` (unit, 33 cases including parameterised ones) and `ApoEngineIntegrationTest`
(H2 in MySQL mode, 9 ordered scenarios).

**Financial-year age and policies**

1. Age is the reference FY start minus the original FY start, and FY parsing is strict.
2. Plantation: P1 = ages 1–3, P2 = exactly ages 5, 7 and 10. Civil: P1 = ages 1–2, P2 = age 6 and above. Age 5
   is never Civil P2.
3. Policy validation rejects overlapping ranges and age 0.

**Exclusion, matching and parsing**

4. An exclusion overrides a matching inclusion, both in unit tests and end to end.
5. The same name under a different group is not excluded, and the lookup uses the full four-field key.
6. The normaliser ignores case and whitespace differences.
7. Records are filtered before writing, in bounded batches, and a source id repeated within a batch is written
   once.
8. The streaming parser detects the "Not covered in APO" marker.

**Integration scenarios**

9. Bootstrap seeds masters, rules, protected exclusions and policies, and creates no rule for excluded rows.
10. Sync stores only matching records.
11. A re-sync deduplicates records, versions changed ones and reuses unchanged ones.
12. Package 1 and Package 2 are generated from local data without calling PARIVESH.
13. Repeated requests are idempotent: by client key, by semantic hash, and by resolved tuple after a sync wait.
14. Concurrent requests and workers create no duplicates.
15. A new rule triggers a re-sync that inserts a previously skipped record.
16. An unknown state is rejected, and a state that was never synced waits for its sync, then completes.

Run with `mvn test`. The full backend suite passes.

---

## 16. Assumptions and open questions

1. **Voluntary Village Relocation.** The "Not covered in APO" rows (sub-activity 31) are excluded with a
   wildcard on work type and activity type. Narrow the exclusion if PARIVESH later splits that group.
2. **Unresolved screenshot items.** Items that could not be located unambiguously in the API hierarchy are
   `UNRESOLVED`, and no rule was created for them. Examples:
   - several animal-rescue items and the forestry support / survey items, whose PARIVESH sub-work-type ids have
     not yet been observed;
   - CAT "plantation to check erosion", which is `NEEDS_CATEGORY`.
3. **Mappings that need business confirmation.**
   - "Office building" and "Staff quarters" are under sub-activity 85 (sub-work types 111 and 112).
   - "Animal rescue centre" is PARIVESH sub-work type 68.
   - IWMP "Weed removal" is limited to Creation and Maintenance.
4. **No source timestamp.** PARIVESH exposes no "source updated at" field, so change detection uses a content
   hash. `source_updated_at` stays null until the API provides it.
5. **Lines without an `id`.** Activity lines without an `id` are skipped and counted, because there is no
   reliable stable key for them. If they matter, the proposed composite key is
   (work_id, activity_name, fin_year, sequence within the work).
6. **Two PARIVESH readers.** The existing `campa_work` nightly sync is unchanged, so PARIVESH is currently read by
   both pipelines. They can be merged later by having the APO sync consume the same stream.
7. **DDL scope.** The DDL script targets fresh installs. Existing databases rely on Hibernate `update` plus
   `ApoSchemaInstaller` for the foreign keys.
8. **No foreign key on `state_id`.** States come from the application map, not from a table.
