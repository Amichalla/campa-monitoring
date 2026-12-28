package in.gov.campa.monitoring.serviceImpl.apo;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import in.gov.campa.monitoring.constant.ApoEnums.RuleChangeType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import in.gov.campa.monitoring.dto.apo.ApoDtos.CombinationInput;
import in.gov.campa.monitoring.jpa.apo.ExcludedActivityCombination;
import in.gov.campa.monitoring.jpa.apo.ReferenceClassificationMapping;
import in.gov.campa.monitoring.jpa.apo.RuleGroup;
import in.gov.campa.monitoring.jpa.apo.RuleVersion;
import in.gov.campa.monitoring.repository.apo.ExcludedActivityCombinationRepository;
import in.gov.campa.monitoring.repository.apo.RuleGroupRepository;
import in.gov.campa.monitoring.repository.apo.RuleVersionRepository;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.service.apo.ClassificationService.Structure;
import in.gov.campa.monitoring.service.apo.PackagePolicyService;
import in.gov.campa.monitoring.serviceImpl.apo.ReferenceResolver.Entry;
import in.gov.campa.monitoring.serviceImpl.apo.ReferenceResolver.ExclusionSeed;
import in.gov.campa.monitoring.serviceImpl.apo.ReferenceResolver.Resolution;
import in.gov.campa.monitoring.serviceImpl.apo.ReferenceResolver.Seed;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ClassificationKey;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ExclusionMarkerDetector;
import in.gov.campa.monitoring.serviceImpl.apo.engine.FilterPipeline.ObservedClassification;
import in.gov.campa.monitoring.serviceImpl.apo.engine.PariveshProgressParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Seeds the engine once (all steps idempotent):
 * <ol>
 * <li>classification masters from the PARIVESH activity tree + values discovered in the bundled response sample;</li>
 * <li>package-year policy version 1 (business defaults);</li>
 * <li>rule version 1: protected "Not covered in APO" exclusions and rule groups for every fully or partially resolved
 * reference entry. Later starts only refresh the resolution of entries not yet applied (never creating rules).</li>
 * </ol>
 */
@Slf4j
@Component
@Order(40)
@RequiredArgsConstructor
public class ApoBootstrap implements ApplicationRunner {
    private final ApoProperties props;
    private final ObjectMapper mapper;
    private final ClassificationService classification;
    private final PackagePolicyService policies;
    private final ReferenceResolver resolver;
    private final RuleServiceImpl rules;
    private final RuleVersionLog versionLog;
    private final RuleVersionRepository versionRepo;
    private final RuleGroupRepository groupRepo;
    private final ExcludedActivityCombinationRepository exclusionRepo;
    private final TransactionTemplate tx;

    @Override
    public void run(ApplicationArguments args) {
        if (!props.bootstrap().enabled()) return;
        try {
            tx.executeWithoutResult(s -> seedMasters());
            tx.executeWithoutResult(s -> policies.ensureDefaults());
            tx.executeWithoutResult(s -> seedRules());
        } catch (RuntimeException ex) {
            // another node may be bootstrapping concurrently; its transaction wins and this one rolls back cleanly
            log.warn("APO bootstrap skipped: {}", ex.getMessage());
        }
    }

    void seedMasters() {
        try (InputStream in = new ClassPathResource(props.bootstrap().treeFile()).getInputStream()) {
            int placed = classification.importTree(in);
            log.info("APO classification tree imported ({} new placements)", placed);
        } catch (java.io.IOException ex) {
            log.warn("APO activity tree not imported: {}", ex.getMessage());
        }
        ClassPathResource sample = new ClassPathResource(props.bootstrap().discoveryFile());
        if (!sample.exists()) return;
        Set<ObservedClassification> seen = new LinkedHashSet<>();
        PariveshProgressParser parser = new PariveshProgressParser(mapper,
                new ExclusionMarkerDetector(props.exclusion().markers(), props.exclusion().fields()));
        try (InputStream in = sample.getInputStream()) {
            parser.parse(in, r -> seen.add(new ObservedClassification(r.activityId(), r.activityName(), r.subActivityId(),
                    r.subActivityName(), r.workTypeId(), r.workTypeName(), r.activityTypeName())));
        } catch (java.io.IOException ex) {
            log.warn("APO discovery sample not scanned: {}", ex.getMessage());
        }
        int placed = classification.registerObserved(seen, MasterSource.DISCOVERED);
        log.info("APO discovery sample scanned: {} classification tuples, {} new placements", seen.size(), placed);
    }

    void seedRules() {
        Seed seed;
        try (InputStream in = new ClassPathResource(props.bootstrap().referenceFile()).getInputStream()) {
            seed = resolver.load(in);
        } catch (java.io.IOException ex) {
            log.warn("APO reference classification not loaded: {}", ex.getMessage());
            return;
        }
        List<Integer> subs = new ArrayList<>();
        seed.entries().forEach(e -> { if (e.subActivityIds() != null) subs.addAll(e.subActivityIds()); });
        Structure st = classification.structure(subs);
        Map<String, Long> typeIds = classification.activityTypeIdsByNormalizedName();
        boolean first = versionRepo.count() == 0;

        if (!first) {
            // refresh suggestions only; administrators apply them explicitly
            for (Entry e : seed.entries()) record(e, resolver.resolve(e, st, typeIds));
            return;
        }
        RuleVersion v = versionLog.open(RuleChangeType.BOOTSTRAP, null, "Initial APO reference classification v" + seed.version(), null);
        int exclusions = 0;
        for (ExclusionSeed x : seed.exclusions() == null ? List.<ExclusionSeed>of() : seed.exclusions()) {
            ExcludedActivityCombination e = new ExcludedActivityCombination();
            e.setActivityId(x.activityId());
            e.setSubActivityId(x.subActivityId());
            e.setWorkTypeId(x.workTypeId());
            e.setActivityTypeId(x.activityTypeId());
            e.setReason(x.reason());
            e.setApprovalReference(x.approvalReference());
            e.setProtectedRule(true);
            e.setCreatedInVersionId(v.getId());
            exclusionRepo.saveAndFlush(e);
            exclusions++;
        }
        int added = 0;
        int groups = 0;
        for (Entry e : seed.entries()) {
            Resolution r = resolver.resolve(e, st, typeIds);
            ReferenceClassificationMapping m = record(e, r);
            List<CombinationInput> combos = resolver.combinations(m);
            if (combos.isEmpty()) continue;
            // exclusions win: a resolved combination covered by a protected exclusion is dropped, never included
            var snapshot = rules.snapshot(v.getId());
            combos = combos.stream().filter(c -> snapshot.exclusionFor(
                    new ClassificationKey(c.activityId(), c.subActivityId(), c.workTypeId(), c.activityTypeId())) == null).toList();
            if (combos.isEmpty()) continue;
            Map<ClassificationKey, WorkCategory> wanted;
            try {
                wanted = rules.validate(combos, null);
            } catch (RuntimeException ex) {
                m.setReason(("Not applied: " + ex.getMessage() + ". " + (m.getReason() == null ? "" : m.getReason())));
                if (m.getReason().length() > 2000) m.setReason(m.getReason().substring(0, 2000));
                continue;
            }
            RuleGroup g = new RuleGroup();
            String name = e.code() + " " + e.title();
            g.setName(name.length() > 200 ? name.substring(0, 200) : name);
            g.setDescription(e.section() + (e.activityDetail() == null ? "" : " - Activity detail: " + e.activityDetail()));
            g.setReferenceCode(e.code());
            g = groupRepo.saveAndFlush(g);
            rules.insert(g.getId(), v.getId(), wanted);
            m.setRuleGroupId(g.getId());
            added += wanted.size();
            groups++;
        }
        versionLog.close(v, added > 0, added, 0, "Bootstrap: " + exclusions + " protected exclusion(s), " + groups + " rule group(s), "
                + added + " combination(s) from reference v" + seed.version());
        log.info("APO bootstrap rule version {}: {} exclusions, {} groups, {} combinations", v.getId(), exclusions, groups, added);
    }

    private ReferenceClassificationMapping record(Entry e, Resolution r) {
        try {
            return resolver.record(e, r);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }


}
