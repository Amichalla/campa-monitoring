package in.gov.campa.monitoring.serviceImpl.apo;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.campa.monitoring.constant.ApoEnums.ResolutionStatus;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import in.gov.campa.monitoring.dto.apo.ApoDtos.CombinationInput;
import in.gov.campa.monitoring.jpa.apo.ReferenceClassificationMapping;
import in.gov.campa.monitoring.repository.apo.ReferenceClassificationMappingRepository;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.service.apo.ClassificationService.Structure;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ClassificationNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Resolves the reference classification (seed/apo-reference-classifications.json) against the PARIVESH hierarchy.
 * Nothing is guessed: a target resolves only when its sub-activity, work type and activity type are all placed in the
 * imported hierarchy. Anything else is recorded as PARTIAL / UNRESOLVED / NEEDS_CATEGORY with the reason, so an
 * administrator can confirm it through the rule builder.
 */
@Component
@RequiredArgsConstructor
public class ReferenceResolver {
    private final ClassificationService classification;
    private final ReferenceClassificationMappingRepository mappings;
    private final ObjectMapper mapper;

    public record Target(List<Integer> workTypeIds, List<String> activityTypeNames, boolean allStages) {}

    public record Entry(String code, String section, String title, String activityDetail, String workCategory,
            Integer activityId, List<Integer> subActivityIds, List<Target> targets, String note) {}

    public record ExclusionSeed(String code, Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId,
            String reason, String approvalReference) {}

    public record Seed(int version, List<ExclusionSeed> exclusions, List<Entry> entries) {}

    public record Resolution(ResolutionStatus status, List<CombinationInput> combinations, String reason) {}

    /** Stored form of a resolved combination (category may be null for NEEDS_CATEGORY suggestions). */
    public record Resolved(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId, WorkCategory workCategory) {}

    public Seed load(InputStream in) throws IOException {
        return mapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false).readValue(in, Seed.class);
    }

    public Resolution resolve(Entry e, Structure st, Map<String, Long> typeIds) {
        WorkCategory category = parseCategory(e.workCategory());
        List<String> problems = new ArrayList<>();
        Set<Resolved> out = new LinkedHashSet<>();
        int parts = 0;
        int resolvedParts = 0;
        List<Integer> subs = e.subActivityIds() == null ? List.of() : e.subActivityIds();
        List<Target> targets = e.targets() == null ? List.of() : e.targets();
        for (Target t : targets) {
            for (Integer sub : subs) {
                if (!st.subBelongs(e.activityId(), sub)) {
                    problems.add("sub-activity " + sub + " is not under activity " + e.activityId());
                    parts++;
                    continue;
                }
                for (Integer wt : t.workTypeIds() == null ? List.<Integer>of() : t.workTypeIds()) {
                    parts++;
                    if (!st.hasPair(sub, wt)) {
                        problems.add("work type " + wt + " not (yet) observed under sub-activity " + sub);
                        continue;
                    }
                    Set<Long> types = new LinkedHashSet<>();
                    boolean ok = true;
                    if (t.allStages()) {
                        types.addAll(st.typesAt(sub, wt));
                        if (types.isEmpty()) {
                            ok = false;
                            problems.add("no activity lines placed under " + sub + "/" + wt);
                        }
                    } else {
                        for (String item : t.activityTypeNames() == null ? List.<String>of() : t.activityTypeNames()) {
                            Set<Long> found = new HashSet<>();
                            for (String alt : item.split("\\|")) {
                                Long id = typeIds.get(ClassificationNormalizer.normalize(alt));
                                if (id != null && st.isValid(e.activityId(), sub, wt, id)) found.add(id);
                            }
                            if (found.isEmpty()) {
                                ok = false;
                                problems.add("'" + item + "' is not placed under " + sub + "/" + wt);
                            }
                            types.addAll(found);
                        }
                    }
                    if (ok) resolvedParts++;
                    for (Long typeId : types) out.add(new Resolved(e.activityId(), sub, wt, typeId, category));
                }
            }
        }
        List<CombinationInput> combos = out.stream()
                .map(r -> new CombinationInput(r.activityId(), r.subActivityId(), r.workTypeId(), r.activityTypeId(), r.workCategory()))
                .toList();
        String note = e.note() == null ? "" : e.note();
        if (targets.isEmpty() || subs.isEmpty()) return new Resolution(ResolutionStatus.UNRESOLVED, List.of(), join("No confirmed PARIVESH mapping", note));
        if (out.isEmpty()) return new Resolution(ResolutionStatus.UNRESOLVED, List.of(), join(String.join("; ", problems), note));
        if (category == null) {
            return new Resolution(ResolutionStatus.NEEDS_CATEGORY, combos, join("Work category is not defined by the reference", note));
        }
        ResolutionStatus status = resolvedParts == parts ? ResolutionStatus.RESOLVED : ResolutionStatus.PARTIAL;
        return new Resolution(status, combos, join(String.join("; ", problems), note));
    }

    /** Creates or refreshes the mapping row; rows already applied to a rule group are left untouched. */
    public ReferenceClassificationMapping record(Entry e, Resolution r) throws IOException {
        ReferenceClassificationMapping m = mappings.findByReferenceCode(e.code()).orElseGet(ReferenceClassificationMapping::new);
        if (m.getRuleGroupId() != null) return m;
        m.setReferenceCode(e.code());
        m.setSection(e.section());
        m.setTitle(e.title());
        m.setWorkCategory(e.workCategory());
        m.setStatus(r.status());
        m.setReason(cut(r.reason(), 2000));
        m.setResolvedCombinations(r.combinations().isEmpty() ? null : mapper.writeValueAsString(r.combinations()));
        m.setReferencePayload(mapper.writeValueAsString(e));
        m.setUpdatedAt(ApoTime.now());
        return mappings.save(m);
    }

    /** Combinations of a mapping that may become rules (resolved and with a category). */
    public List<CombinationInput> combinations(ReferenceClassificationMapping m) {
        if (m.getResolvedCombinations() == null
                || (m.getStatus() != ResolutionStatus.RESOLVED && m.getStatus() != ResolutionStatus.PARTIAL)) {
            return List.of();
        }
        try {
            List<CombinationInput> list = mapper.readValue(m.getResolvedCombinations(), new TypeReference<List<CombinationInput>>() {});
            return list.stream().filter(c -> c.workCategory() != null).toList();
        } catch (IOException ex) {
            throw new IllegalStateException("Corrupt resolved combinations for " + m.getReferenceCode(), ex);
        }
    }

    public static WorkCategory parseCategory(String s) {
        if (s == null || s.isBlank()) return null;
        return WorkCategory.valueOf(s.trim());
    }

    private static String join(String a, String b) {
        if (a == null || a.isBlank()) return b;
        if (b == null || b.isBlank()) return a;
        return a + ". " + b;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
