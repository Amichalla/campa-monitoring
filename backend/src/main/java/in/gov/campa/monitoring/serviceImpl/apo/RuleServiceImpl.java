package in.gov.campa.monitoring.serviceImpl.apo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import in.gov.campa.monitoring.constant.ApoEnums.RuleChangeType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import in.gov.campa.monitoring.dto.apo.ApoDtos.CombinationInput;
import in.gov.campa.monitoring.dto.apo.ApoDtos.CombinationView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRetireRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewResponse;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewRow;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewStatus;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ReferenceMappingView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleChangeResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupSummary;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleVersionView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.apo.ExcludedActivityCombination;
import in.gov.campa.monitoring.jpa.apo.ReferenceClassificationMapping;
import in.gov.campa.monitoring.jpa.apo.RuleCombination;
import in.gov.campa.monitoring.jpa.apo.RuleGroup;
import in.gov.campa.monitoring.jpa.apo.RuleVersion;
import in.gov.campa.monitoring.repository.apo.ExcludedActivityCombinationRepository;
import in.gov.campa.monitoring.repository.apo.ReferenceClassificationMappingRepository;
import in.gov.campa.monitoring.repository.apo.RuleCombinationRepository;
import in.gov.campa.monitoring.repository.apo.RuleGroupRepository;
import in.gov.campa.monitoring.repository.apo.RuleVersionRepository;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.service.apo.ClassificationService.Names;
import in.gov.campa.monitoring.service.apo.ClassificationService.Structure;
import in.gov.campa.monitoring.service.apo.RuleService;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ClassificationKey;
import in.gov.campa.monitoring.serviceImpl.apo.engine.RuleSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RuleServiceImpl implements RuleService {
    static final int MAX_PREVIEW_ROWS = 5000;

    private final RuleGroupRepository groupRepo;
    private final RuleCombinationRepository combinationRepo;
    private final RuleVersionRepository versionRepo;
    private final ExcludedActivityCombinationRepository exclusionRepo;
    private final ReferenceClassificationMappingRepository mappingRepo;
    private final ClassificationService classification;
    private final RuleVersionLog log;
    private final ReferenceResolver referenceResolver;

    // ------------------------------------------------------------------ queries

    @Override
    @Transactional(readOnly = true)
    public List<RuleGroupSummary> groups() {
        Map<Long, Long> counts = combinationRepo.findByActiveTrue().stream()
                .collect(Collectors.groupingBy(RuleCombination::getRuleGroupId, Collectors.counting()));
        return groupRepo.findAll(Sort.by("name")).stream()
                .map(g -> new RuleGroupSummary(g.getId(), g.getName(), g.getDescription(), g.isActive(), g.getReferenceCode(),
                        counts.getOrDefault(g.getId(), 0L), g.getCreatedAt(), g.getUpdatedAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public RuleGroupView group(Long id) {
        return view(load(id), classification.names());
    }

    @Override
    @Transactional(readOnly = true)
    public long currentVersionId() {
        return versionRepo.findTopByOrderByIdDesc().map(RuleVersion::getId).orElse(0L);
    }

    @Override
    @Transactional(readOnly = true)
    public RuleSnapshot snapshot(long v) {
        List<RuleSnapshot.Inclusion> inc = combinationRepo.findValidAt(v).stream()
                .map(c -> new RuleSnapshot.Inclusion(c.getId(), key(c), c.getWorkCategory())).toList();
        List<RuleSnapshot.Exclusion> exc = exclusionRepo.findValidAt(v).stream()
                .map(e -> new RuleSnapshot.Exclusion(e.getId(), key(e))).toList();
        return RuleSnapshot.of(v, inc, exc);
    }

    @Override
    @Transactional(readOnly = true)
    public PageView<RuleVersionView> versions(Long ruleGroupId, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200));
        Page<RuleVersion> p = ruleGroupId != null ? versionRepo.findByRuleGroupIdOrderByIdDesc(ruleGroupId, pageable)
                : versionRepo.findAllByOrderByIdDesc(pageable);
        return new PageView<>(p.getContent().stream().map(RuleServiceImpl::view).toList(), p.getNumber(), p.getSize(), p.getTotalElements());
    }

    // ------------------------------------------------------------------ preview

    @Override
    @Transactional(readOnly = true)
    public PreviewResponse preview(PreviewRequest r) {
        Structure st = classification.structure(r.subActivityIds());
        Names names = classification.names();
        RuleSnapshot active = snapshot(currentVersionId());
        Map<ClassificationKey, RuleCombination> taken = new HashMap<>();
        for (RuleCombination c : combinationRepo.findActiveBySubActivityIdIn(new HashSet<>(r.subActivityIds()))) taken.put(key(c), c);
        Map<Long, String> groupNames = new HashMap<>();

        long product = (long) distinct(r.activityIds()).size() * distinct(r.subActivityIds()).size()
                * distinct(r.workTypeIds()).size() * distinct(r.activityTypeIds()).size();
        List<PreviewRow> rows = new ArrayList<>();
        for (Integer a : distinct(r.activityIds())) {
            for (Integer s : distinct(r.subActivityIds())) {
                if (!st.subBelongs(a, s)) continue;
                for (Integer w : distinct(r.workTypeIds())) {
                    if (!st.hasPair(s, w)) continue;
                    for (Long t : distinct(r.activityTypeIds())) {
                        if (!st.isValid(a, s, w, t)) continue;
                        if (rows.size() >= MAX_PREVIEW_ROWS) {
                            throw ApiException.badRequest("Selection produces more than " + MAX_PREVIEW_ROWS + " valid combinations; narrow it down");
                        }
                        ClassificationKey k = new ClassificationKey(a, s, w, t);
                        Long exclusionId = active.exclusionFor(k);
                        RuleCombination existing = taken.get(k);
                        PreviewStatus status = exclusionId != null ? PreviewStatus.EXCLUDED
                                : existing == null ? PreviewStatus.VALID
                                : existing.getRuleGroupId().equals(r.ruleGroupId()) ? PreviewStatus.ALREADY_IN_GROUP
                                : PreviewStatus.DUPLICATE_IN_OTHER_GROUP;
                        Long gid = existing == null ? null : existing.getRuleGroupId();
                        String gname = gid == null ? null
                                : groupNames.computeIfAbsent(gid, id -> groupRepo.findById(id).map(RuleGroup::getName).orElse(null));
                        rows.add(new PreviewRow(a, names.activity(a), s, names.subActivity(s), w, names.workType(w), t,
                                names.activityType(t), existing != null && status == PreviewStatus.ALREADY_IN_GROUP
                                        ? existing.getWorkCategory() : r.workCategory(),
                                status, gid, gname, exclusionId));
                    }
                }
            }
        }
        return new PreviewResponse(rows, product, (int) Math.min(Integer.MAX_VALUE, product - rows.size()));
    }

    // ------------------------------------------------------------------ rule groups

    @Override
    @Transactional
    public RuleChangeResult create(RuleGroupRequest r, Long actorId) {
        log.lock();
        String name = r.ruleGroupName().trim();
        groupRepo.findByNameIgnoreCase(name).ifPresent(g -> {
            throw new ApiException(HttpStatus.CONFLICT, "Rule group '" + name + "' already exists (id " + g.getId() + ")");
        });
        Map<ClassificationKey, WorkCategory> wanted = validate(r.combinations(), null);

        RuleGroup g = new RuleGroup();
        g.setName(name);
        g.setDescription(blankToNull(r.description()));
        g.setCreatedBy(actorId);
        g.setUpdatedBy(actorId);
        g = groupRepo.saveAndFlush(g);

        RuleVersion v = log.open(RuleChangeType.CREATE, g.getId(), r.reason(), actorId);
        insert(g.getId(), v.getId(), wanted);
        RuleVersionLog.Recorded rec = log.close(v, !wanted.isEmpty(), wanted.size(), 0,
                "Created rule group '" + name + "' with " + wanted.size() + " combination(s)");
        return result(g, rec);
    }

    @Override
    @Transactional
    public RuleChangeResult update(Long id, RuleGroupRequest r, Long actorId) {
        log.lock();
        RuleGroup g = load(id);
        String name = r.ruleGroupName().trim();
        groupRepo.findByNameIgnoreCase(name).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw new ApiException(HttpStatus.CONFLICT, "Rule group '" + name + "' already exists (id " + o.getId() + ")");
        });
        g.setName(name);
        g.setDescription(blankToNull(r.description()));
        g.setUpdatedBy(actorId);
        g.setUpdatedAt(ApoTime.now());
        if (!g.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "Rule group is inactive; activate it before changing its combinations");
        }
        Map<ClassificationKey, WorkCategory> wanted = validate(r.combinations(), id);
        Map<ClassificationKey, RuleCombination> current = new LinkedHashMap<>();
        for (RuleCombination c : combinationRepo.findByRuleGroupIdAndActiveTrueOrderByIdAsc(id)) current.put(key(c), c);

        List<RuleCombination> retire = new ArrayList<>();
        Map<ClassificationKey, WorkCategory> add = new LinkedHashMap<>();
        current.forEach((k, c) -> {
            WorkCategory w = wanted.get(k);
            if (w == null || w != c.getWorkCategory()) retire.add(c);
        });
        wanted.forEach((k, w) -> {
            RuleCombination c = current.get(k);
            if (c == null || c.getWorkCategory() != w) add.put(k, w);
        });
        groupRepo.saveAndFlush(g);
        if (retire.isEmpty() && add.isEmpty()) {
            return result(g, new RuleVersionLog.Recorded(versionRepo.findTopByOrderByIdDesc().orElse(null), 0, 0));
        }
        // coverage grows only when a combination not matched before is added; category changes reuse stored records
        boolean newCoverage = add.keySet().stream().anyMatch(k -> !current.containsKey(k));
        RuleVersion v = log.open(RuleChangeType.UPDATE, id, r.reason(), actorId);
        retire(retire, v.getId());
        insert(id, v.getId(), add);
        RuleVersionLog.Recorded rec = log.close(v, newCoverage, add.size(), retire.size(),
                "Updated rule group '" + name + "': +" + add.size() + " / -" + retire.size() + " combination(s)");
        return result(g, rec);
    }

    @Override
    @Transactional
    public RuleChangeResult deactivate(Long id, String reason, Long actorId) {
        log.lock();
        RuleGroup g = load(id);
        if (!g.isActive()) throw new ApiException(HttpStatus.CONFLICT, "Rule group is already inactive");
        List<RuleCombination> current = combinationRepo.findByRuleGroupIdAndActiveTrueOrderByIdAsc(id);
        RuleVersion v = log.open(RuleChangeType.DEACTIVATE, id, reason, actorId);
        retire(current, v.getId());
        g.setActive(false);
        g.setDeactivatedInVersionId(v.getId());
        g.setUpdatedBy(actorId);
        g.setUpdatedAt(ApoTime.now());
        groupRepo.saveAndFlush(g);
        RuleVersionLog.Recorded rec = log.close(v, false, 0, current.size(),
                "Deactivated rule group '" + g.getName() + "' (" + current.size() + " combination(s) retired)");
        return result(g, rec);
    }

    @Override
    @Transactional
    public RuleChangeResult activate(Long id, String reason, Long actorId) {
        log.lock();
        RuleGroup g = load(id);
        if (g.isActive()) throw new ApiException(HttpStatus.CONFLICT, "Rule group is already active");
        List<CombinationInput> restore = g.getDeactivatedInVersionId() == null ? List.of()
                : combinationRepo.findByRuleGroupIdAndRetiredInVersionId(id, g.getDeactivatedInVersionId()).stream()
                        .map(c -> new CombinationInput(c.getActivityId(), c.getSubActivityId(), c.getWorkTypeId(),
                                c.getActivityTypeId(), c.getWorkCategory()))
                        .toList();
        Map<ClassificationKey, WorkCategory> wanted = restore.isEmpty() ? Map.of() : validate(restore, id);
        RuleVersion v = log.open(RuleChangeType.ACTIVATE, id, reason, actorId);
        insert(id, v.getId(), wanted);
        g.setActive(true);
        g.setDeactivatedInVersionId(null);
        g.setUpdatedBy(actorId);
        g.setUpdatedAt(ApoTime.now());
        groupRepo.saveAndFlush(g);
        RuleVersionLog.Recorded rec = log.close(v, !wanted.isEmpty(), wanted.size(), 0,
                "Activated rule group '" + g.getName() + "' (" + wanted.size() + " combination(s) restored)");
        return result(g, rec);
    }

    // ------------------------------------------------------------------ exclusions

    @Override
    @Transactional(readOnly = true)
    public List<ExclusionView> exclusions(boolean includeRetired) {
        Names n = classification.names();
        List<ExcludedActivityCombination> list = includeRetired ? exclusionRepo.findAllByOrderByIdDesc() : exclusionRepo.findByActiveTrueOrderByIdAsc();
        return list.stream().map(e -> view(e, n)).toList();
    }

    @Override
    @Transactional
    public ExclusionView addExclusion(ExclusionRequest r, Long actorId) {
        log.lock();
        if (r.activityId() == null && r.subActivityId() == null && r.workTypeId() == null && r.activityTypeId() == null) {
            throw ApiException.badRequest("An exclusion must name at least one classification level");
        }
        Names n = classification.names();
        if (r.activityId() != null && n.activity(r.activityId()) == null) throw ApiException.badRequest("Unknown activity " + r.activityId());
        if (r.subActivityId() != null && n.subActivity(r.subActivityId()) == null) throw ApiException.badRequest("Unknown sub-activity " + r.subActivityId());
        if (r.workTypeId() != null && n.workType(r.workTypeId()) == null) throw ApiException.badRequest("Unknown work type " + r.workTypeId());
        if (r.activityTypeId() != null && n.activityType(r.activityTypeId()) == null) throw ApiException.badRequest("Unknown activity type " + r.activityTypeId());
        ClassificationKey pattern = new ClassificationKey(r.activityId(), r.subActivityId(), r.workTypeId(), r.activityTypeId());
        boolean duplicate = exclusionRepo.findByActiveTrueOrderByIdAsc().stream().anyMatch(e -> key(e).equals(pattern));
        if (duplicate) throw new ApiException(HttpStatus.CONFLICT, "An identical active exclusion already exists");

        RuleVersion v = log.open(RuleChangeType.EXCLUSION_ADD, null, r.reason(), actorId);
        ExcludedActivityCombination e = new ExcludedActivityCombination();
        e.setActivityId(r.activityId());
        e.setSubActivityId(r.subActivityId());
        e.setWorkTypeId(r.workTypeId());
        e.setActivityTypeId(r.activityTypeId());
        e.setReason(r.reason().trim());
        e.setApprovalReference(r.approvalReference().trim());
        e.setProtectedRule(true);
        e.setCreatedInVersionId(v.getId());
        e.setCreatedBy(actorId);
        e = exclusionRepo.saveAndFlush(e);
        RuleSnapshot only = RuleSnapshot.of(v.getId(), List.of(), List.of(new RuleSnapshot.Exclusion(e.getId(), pattern)));
        long overridden = combinationRepo.findByActiveTrue().stream().filter(c -> only.exclusionFor(key(c)) != null).count();
        // narrowing scope never needs PARIVESH again: stored rows are filtered by the exclusion at generation time
        log.close(v, false, 0, 0, "Added protected exclusion #" + e.getId() + " " + pattern + " (approval " + e.getApprovalReference()
                + "); overrides " + overridden + " active rule combination(s)");
        return view(e, n);
    }

    @Override
    @Transactional
    public ExclusionView retireExclusion(Long id, ExclusionRetireRequest r, Long actorId) {
        log.lock();
        ExcludedActivityCombination e = exclusionRepo.findById(id).orElseThrow(() -> ApiException.notFound("Exclusion"));
        if (!e.isActive()) throw new ApiException(HttpStatus.CONFLICT, "Exclusion is already retired");
        RuleVersion v = log.open(RuleChangeType.EXCLUSION_RETIRE, null, r.reason(), actorId);
        e.setActive(false);
        e.setRetiredInVersionId(v.getId());
        e.setRetiredApprovalReference(r.approvalReference().trim());
        e.setRetiredReason(r.reason().trim());
        e.setRetiredBy(actorId);
        e.setRetiredAt(ApoTime.now());
        exclusionRepo.saveAndFlush(e);
        // records skipped by this exclusion were never stored: re-read PARIVESH
        log.close(v, true, 0, 0, "Retired protected exclusion #" + e.getId() + " " + key(e) + " (approval " + e.getRetiredApprovalReference() + ")");
        return view(e, classification.names());
    }

    // ------------------------------------------------------------------ reference mappings

    @Override
    @Transactional(readOnly = true)
    public List<ReferenceMappingView> referenceMappings() {
        return mappingRepo.findAllByOrderByReferenceCodeAsc().stream()
                .map(m -> new ReferenceMappingView(m.getReferenceCode(), m.getSection(), m.getTitle(), m.getWorkCategory(),
                        m.getStatus(), m.getReason(), m.getResolvedCombinations(), m.getRuleGroupId(), m.getUpdatedAt()))
                .toList();
    }

    @Override
    @Transactional
    public RuleChangeResult applyReferenceMapping(String code, Long actorId) {
        ReferenceClassificationMapping m = mappingRepo.findByReferenceCode(code).orElseThrow(() -> ApiException.notFound("Reference mapping"));
        if (m.getRuleGroupId() != null) throw new ApiException(HttpStatus.CONFLICT, "Reference mapping already has rule group " + m.getRuleGroupId());
        List<CombinationInput> combos = referenceResolver.combinations(m);
        if (combos.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Reference mapping " + code + " is " + m.getStatus()
                    + " and has no resolved combinations: " + m.getReason());
        }
        String name = m.getReferenceCode() + " " + m.getTitle();
        RuleChangeResult res = create(new RuleGroupRequest(name.length() > 200 ? name.substring(0, 200) : name, m.getSection(),
                "Applied reference mapping " + code, combos), actorId);
        RuleGroup g = groupRepo.findById(res.group().id()).orElseThrow();
        g.setReferenceCode(code);
        groupRepo.save(g);
        m.setRuleGroupId(g.getId());
        m.setUpdatedAt(ApoTime.now());
        mappingRepo.save(m);
        return res;
    }

    // ------------------------------------------------------------------ internals

    /**
     * Validates a requested combination set: structural validity against the classification hierarchy, no duplicates in
     * the request, no explicit "Not covered in APO" exclusion match (exclusions always win), and no overlap with another
     * group's active combinations.
     */
    public Map<ClassificationKey, WorkCategory> validate(List<CombinationInput> combos, Long ownGroupId) {
        Structure st = classification.structure(combos.stream().map(CombinationInput::subActivityId).collect(Collectors.toSet()));
        Map<ClassificationKey, WorkCategory> wanted = new LinkedHashMap<>();
        List<String> invalid = new ArrayList<>();
        List<String> dup = new ArrayList<>();
        for (CombinationInput c : combos) {
            ClassificationKey k = new ClassificationKey(c.activityId(), c.subActivityId(), c.workTypeId(), c.activityTypeId());
            String why = st.whyInvalid(c.activityId(), c.subActivityId(), c.workTypeId(), c.activityTypeId());
            if (why != null) invalid.add(k + ": " + why);
            else if (wanted.putIfAbsent(k, c.workCategory()) != null) dup.add(k.toString());
        }
        if (!invalid.isEmpty()) throw ApiException.badRequest("Invalid combination(s): " + limit(invalid));
        if (!dup.isEmpty()) throw ApiException.badRequest("Duplicate combination(s) in request: " + limit(dup));

        RuleSnapshot current = snapshot(currentVersionId());
        List<String> excluded = new ArrayList<>();
        for (ClassificationKey k : wanted.keySet()) {
            Long ex = current.exclusionFor(k);
            if (ex != null) excluded.add(k + " (exclusion #" + ex + ")");
        }
        if (!excluded.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Combination(s) are protected 'Not covered in APO' exclusions and cannot be included: " + limit(excluded));
        }
        Set<Integer> subs = wanted.keySet().stream().map(ClassificationKey::subActivityId).collect(Collectors.toSet());
        List<String> conflicts = new ArrayList<>();
        for (RuleCombination c : combinationRepo.findActiveBySubActivityIdIn(subs)) {
            if (!c.getRuleGroupId().equals(ownGroupId) && wanted.containsKey(key(c))) {
                conflicts.add(key(c) + " (rule group " + c.getRuleGroupId() + ")");
            }
        }
        if (!conflicts.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "Combination(s) already active in another rule group: " + limit(conflicts));
        }
        return wanted;
    }

    public void insert(Long groupId, Long versionId, Map<ClassificationKey, WorkCategory> combos) {
        List<RuleCombination> rows = new ArrayList<>(combos.size());
        combos.forEach((k, w) -> {
            RuleCombination c = new RuleCombination();
            c.setRuleGroupId(groupId);
            c.setRuleVersionId(versionId);
            c.setActivityId(k.activityId());
            c.setSubActivityId(k.subActivityId());
            c.setWorkTypeId(k.workTypeId());
            c.setActivityTypeId(k.activityTypeId());
            c.setWorkCategory(w);
            rows.add(c);
        });
        combinationRepo.saveAll(rows);
        combinationRepo.flush();
    }

    private void retire(Collection<RuleCombination> rows, Long versionId) {
        Instant now = ApoTime.now();
        for (RuleCombination c : rows) {
            c.setActive(false);
            c.setActiveMarker(null);
            c.setRetiredInVersionId(versionId);
            c.setRetiredAt(now);
        }
        combinationRepo.saveAll(rows);
        // flush retirements before re-inserting the same key (Hibernate orders inserts before updates)
        combinationRepo.flush();
    }

    private RuleGroup load(Long id) {
        return groupRepo.findById(id).orElseThrow(() -> ApiException.notFound("Rule group"));
    }

    private RuleChangeResult result(RuleGroup g, RuleVersionLog.Recorded rec) {
        RuleVersion v = rec.version();
        return new RuleChangeResult(view(g, classification.names()), v == null ? null : v.getId(), v != null && v.isRequiresResync(),
                v == null ? 0 : v.getCombinationsAdded(), v == null ? 0 : v.getCombinationsRetired(), rec.statesMarked(), rec.statesQueued());
    }

    private RuleGroupView view(RuleGroup g, Names n) {
        List<CombinationView> combos = combinationRepo.findByRuleGroupIdOrderByIdAsc(g.getId()).stream()
                .map(c -> new CombinationView(c.getId(), c.getActivityId(), n.activity(c.getActivityId()), c.getSubActivityId(),
                        n.subActivity(c.getSubActivityId()), c.getWorkTypeId(), n.workType(c.getWorkTypeId()), c.getActivityTypeId(),
                        n.activityType(c.getActivityTypeId()), c.getWorkCategory(), c.isActive(), c.getRuleVersionId(),
                        c.getRetiredInVersionId(), c.getCreatedAt(), c.getRetiredAt()))
                .toList();
        return new RuleGroupView(g.getId(), g.getName(), g.getDescription(), g.isActive(), g.getReferenceCode(), g.getCreatedAt(),
                g.getUpdatedAt(), combos);
    }

    private static RuleVersionView view(RuleVersion v) {
        return new RuleVersionView(v.getId(), v.getChangeType(), v.getRuleGroupId(), v.getReason(), v.isRequiresResync(),
                v.getCombinationsAdded(), v.getCombinationsRetired(), v.getDetail(), v.getCreatedBy(), v.getCreatedAt());
    }

    static ExclusionView view(ExcludedActivityCombination e, Names n) {
        return new ExclusionView(e.getId(), e.getActivityId(), n.activity(e.getActivityId()), e.getSubActivityId(),
                n.subActivity(e.getSubActivityId()), e.getWorkTypeId(), n.workType(e.getWorkTypeId()), e.getActivityTypeId(),
                n.activityType(e.getActivityTypeId()), e.getReason(), e.getApprovalReference(), e.isProtectedRule(), e.isActive(),
                e.getCreatedInVersionId(), e.getRetiredInVersionId(), e.getRetiredApprovalReference(), e.getRetiredReason(),
                e.getCreatedBy(), e.getCreatedAt(), e.getRetiredBy(), e.getRetiredAt());
    }

    static ClassificationKey key(RuleCombination c) {
        return new ClassificationKey(c.getActivityId(), c.getSubActivityId(), c.getWorkTypeId(), c.getActivityTypeId());
    }

    static ClassificationKey key(ExcludedActivityCombination e) {
        return new ClassificationKey(e.getActivityId(), e.getSubActivityId(), e.getWorkTypeId(), e.getActivityTypeId());
    }

    private static PageRequest pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200));
    }

    private static <T> List<T> distinct(List<T> list) {
        return list.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static String limit(List<String> items) {
        return items.size() <= 20 ? String.join("; ", items) : String.join("; ", items.subList(0, 20)) + "; … (" + items.size() + " total)";
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
