package in.gov.campa.monitoring.serviceImpl.apo.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Pure engine tests: financial-year age, package policies, exclusion priority, filtering and streaming parser. */
class ApoEngineTest {

    private static final PackagePolicySet POLICY = PackagePolicySet.of(PackagePolicySet.defaults());
    private static final FinancialYear ORIGINAL = FinancialYear.parse("2025-2026");

    // ---------- financial year ----------

    @Test
    void ageIsReferenceStartMinusOriginalStart() {
        assertThat(FinancialYear.age(ORIGINAL, FinancialYear.parse("2025-2026"))).isZero();
        assertThat(FinancialYear.age(ORIGINAL, FinancialYear.parse("2026-2027"))).isEqualTo(1);
        assertThat(FinancialYear.age(ORIGINAL, FinancialYear.parse("2035-2036"))).isEqualTo(10);
        assertThat(FinancialYear.age(ORIGINAL, FinancialYear.parse("2024-2025"))).isEqualTo(-1);
    }

    @Test
    void financialYearParsingIsStrict() {
        assertThat(FinancialYear.parse("2025-26")).isEqualTo(ORIGINAL);
        assertThat(FinancialYear.parse(" 2099-2100 ").startYear()).isEqualTo(2099);
        assertThatThrownBy(() -> FinancialYear.parse("2025-2027")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialYear.parse("2025")).isInstanceOf(IllegalArgumentException.class);
        assertThat(FinancialYear.tryParse("garbage")).isNull();
        assertThat(FinancialYear.tryParse(null)).isNull();
    }

    // ---------- package policies (sections 11 and 12) ----------

    @ParameterizedTest(name = "PLANTATION {0} -> {1}")
    @CsvSource({ "2025-2026,NONE", "2026-2027,PACKAGE_1", "2027-2028,PACKAGE_1", "2028-2029,PACKAGE_1", "2029-2030,NONE",
            "2030-2031,PACKAGE_2", "2031-2032,NONE", "2032-2033,PACKAGE_2", "2033-2034,NONE", "2034-2035,NONE",
            "2035-2036,PACKAGE_2", "2036-2037,NONE" })
    void plantationPolicy(String referenceFy, String expected) {
        assertThat(evaluate(WorkCategory.PLANTATION, referenceFy)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "CIVIL_OTHER {0} -> {1}")
    @CsvSource({ "2025-2026,NONE", "2026-2027,PACKAGE_1", "2027-2028,PACKAGE_1", "2028-2029,NONE", "2029-2030,NONE",
            "2030-2031,NONE", "2031-2032,PACKAGE_2", "2032-2033,PACKAGE_2", "2035-2036,PACKAGE_2", "2045-2046,PACKAGE_2" })
    void civilPolicy(String referenceFy, String expected) {
        assertThat(evaluate(WorkCategory.CIVIL_OTHER, referenceFy)).isEqualTo(expected);
    }

    @Test
    void year5IsPlantationPackage2ButNeverCivilPackage2() {
        assertThat(POLICY.evaluate(WorkCategory.PLANTATION, 5)).contains(PackageType.PACKAGE_2);
        assertThat(POLICY.evaluate(WorkCategory.CIVIL_OTHER, 5)).isEmpty();
        assertThat(POLICY.evaluate(WorkCategory.CIVIL_OTHER, 6)).contains(PackageType.PACKAGE_2);
    }

    @Test
    void policyValidationRejectsOverlapsAndYearZero() {
        assertThat(PackagePolicySet.validate(List.of(
                new PackagePolicySet.AgeRange(WorkCategory.CIVIL_OTHER, PackageType.PACKAGE_1, 1, 3),
                new PackagePolicySet.AgeRange(WorkCategory.CIVIL_OTHER, PackageType.PACKAGE_2, 3, null)))).isNotEmpty();
        assertThat(PackagePolicySet.validate(List.of(
                new PackagePolicySet.AgeRange(WorkCategory.PLANTATION, PackageType.PACKAGE_1, 0, 3)))).isNotEmpty();
        assertThat(PackagePolicySet.validate(PackagePolicySet.defaults())).isEmpty();
    }

    private static String evaluate(WorkCategory c, String referenceFy) {
        int age = FinancialYear.age(ORIGINAL, FinancialYear.parse(referenceFy));
        Optional<PackageType> p = POLICY.evaluate(c, age);
        return p.map(Enum::name).orElse("NONE");
    }

    // ---------- rule snapshot: exclusion priority ----------

    private static final ClassificationKey CA_PRE_FENCING = new ClassificationKey(11, 16, 1, 100L);
    private static final ClassificationKey VVR_REHAB = new ClassificationKey(12, 31, 0, 500L);

    @Test
    void exclusionOverridesMatchingInclusion() {
        RuleSnapshot s = RuleSnapshot.of(1,
                List.of(new RuleSnapshot.Inclusion(1, VVR_REHAB, WorkCategory.CIVIL_OTHER),
                        new RuleSnapshot.Inclusion(2, CA_PRE_FENCING, WorkCategory.CIVIL_OTHER)),
                List.of(new RuleSnapshot.Exclusion(9, new ClassificationKey(12, 31, null, null))));
        assertThat(s.classify(VVR_REHAB).outcome()).isEqualTo(RuleSnapshot.Outcome.EXCLUDED);
        assertThat(s.classify(VVR_REHAB).exclusionId()).isEqualTo(9L);
        assertThat(s.classify(CA_PRE_FENCING).outcome()).isEqualTo(RuleSnapshot.Outcome.MATCHED);
    }

    @Test
    void sameActivityNameUnderDifferentGroupIsNotExcluded() {
        // "Fencing" (type 100) is excluded only under activity 12 / sub 31; the identical name under CA stays eligible
        RuleSnapshot s = RuleSnapshot.of(1, List.of(new RuleSnapshot.Inclusion(2, CA_PRE_FENCING, WorkCategory.CIVIL_OTHER)),
                List.of(new RuleSnapshot.Exclusion(9, new ClassificationKey(12, 31, 1, 100L))));
        assertThat(s.classify(CA_PRE_FENCING).outcome()).isEqualTo(RuleSnapshot.Outcome.MATCHED);
        assertThat(s.classify(new ClassificationKey(12, 31, 1, 100L)).outcome()).isEqualTo(RuleSnapshot.Outcome.EXCLUDED);
    }

    @Test
    void lookupUsesTheCompleteFourFieldCombination() {
        RuleSnapshot s = RuleSnapshot.of(1, List.of(new RuleSnapshot.Inclusion(2, CA_PRE_FENCING, WorkCategory.CIVIL_OTHER)), List.of());
        assertThat(s.classify(new ClassificationKey(11, 17, 1, 100L)).outcome()).isEqualTo(RuleSnapshot.Outcome.NOT_MATCHED);
        assertThat(s.classify(new ClassificationKey(11, 16, 4, 100L)).outcome()).isEqualTo(RuleSnapshot.Outcome.NOT_MATCHED);
        assertThat(s.classify(new ClassificationKey(11, 16, 1, null)).outcome()).isEqualTo(RuleSnapshot.Outcome.NOT_MATCHED);
        assertThatThrownBy(() -> RuleSnapshot.of(1, List.of(), List.of(new RuleSnapshot.Exclusion(1, new ClassificationKey(null, null, null, null)))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizerIgnoresCaseAndWhitespace() {
        assertThat(ClassificationNormalizer.normalize("  Soil &  Water   Conservation Structures "))
                .isEqualTo(ClassificationNormalizer.normalize("soil & water conservation structures"));
        assertThat(ClassificationNormalizer.normalize(null)).isEmpty();
    }

    // ---------- filter pipeline ----------

    @Test
    void pipelineFiltersBeforeWritingInBoundedBatches() {
        RuleSnapshot rules = RuleSnapshot.of(3, List.of(new RuleSnapshot.Inclusion(2, CA_PRE_FENCING, WorkCategory.CIVIL_OTHER)),
                List.of(new RuleSnapshot.Exclusion(9, new ClassificationKey(12, 31, null, null))));
        Map<String, Long> types = Map.of(ClassificationNormalizer.normalize("Fencing"), 100L, ClassificationNormalizer.normalize("Rehab"), 500L);
        List<Integer> batchSizes = new ArrayList<>();
        FilterPipeline p = new FilterPipeline(34, rules, types::get, b -> {
            batchSizes.add(b.size());
            return new FilterPipeline.BatchResult(b.size(), 0, 0);
        }, 3, null);

        for (long i = 1; i <= 7; i++) p.accept(rec(i, 11, 16, 1, "Fencing", false)); // 7 matching
        for (long i = 100; i < 120; i++) p.accept(rec(i, 11, 16, 4, "Fencing", false)); // 20 wrong work type
        p.accept(rec(200L, 12, 31, 0, "Rehab", false)); // protected exclusion
        p.accept(rec(201L, 11, 16, 1, "Fencing", true)); // explicit "Not covered in APO" marker
        p.accept(rec(null, 11, 16, 1, "Fencing", false)); // no id
        FilterPipeline.Counts c = p.finish();

        assertThat(c.read).isEqualTo(30);
        assertThat(c.matched).isEqualTo(7);
        assertThat(c.notMatched).isEqualTo(20);
        assertThat(c.excludedByRule).isEqualTo(1);
        assertThat(c.excludedByMarker).isEqualTo(1);
        assertThat(c.skippedMissingId).isEqualTo(1);
        assertThat(c.inserted).isEqualTo(7);
        assertThat(batchSizes).containsExactly(3, 3, 1);
    }

    @Test
    void repeatedSourceIdInsideOneBatchIsWrittenOnce() {
        RuleSnapshot rules = RuleSnapshot.of(3, List.of(new RuleSnapshot.Inclusion(2, CA_PRE_FENCING, WorkCategory.CIVIL_OTHER)), List.of());
        List<List<ProgressRecord>> batches = new ArrayList<>();
        FilterPipeline p = new FilterPipeline(34, rules, n -> 100L, b -> {
            batches.add(b);
            return new FilterPipeline.BatchResult(b.size(), 0, 0);
        }, 10, null);
        p.accept(rec(1L, 11, 16, 1, "Fencing", false));
        p.accept(rec(1L, 11, 16, 1, "Fencing", false));
        FilterPipeline.Counts c = p.finish();
        assertThat(c.duplicatesInBatch).isEqualTo(1);
        assertThat(batches).hasSize(1);
        assertThat(batches.get(0)).hasSize(1);
    }

    private static SourceRecord rec(Long id, int act, int sub, int wt, String type, boolean marker) {
        return new SourceRecord(id, 77L, "W-77", 34, 1, "Div", act, "A" + act, sub, "S" + sub, wt, "WT" + wt, type, "2025-2026",
                BigDecimal.ONE, null, null, null, null, null, marker);
    }

    // ---------- streaming parser ----------

    @Test
    void parserStreamsWorksAndDetectsNotCoveredMarker() throws Exception {
        String json = """
                {"status":200,"message":"ok","data":{"consApoWorkList":{"Sec 6(a)":{"CA":[
                  {"work_id":5,"work_generated_id":"W5","state_id":34,"major_id":11,"main_name":"Sec 6(a)","majorhead_id":16,
                   "majorhead_name":"CA","work_type":1,"work_type_name":"Pre-plantation","financial_year":"2025-2026",
                   "activity_list":"[{\\"id\\":501,\\"activity_name\\":\\"Fencing\\",\\"quantity\\":\\"1,200.5\\"},{\\"id\\":502,\\"activity_name\\":\\"X\\",\\"description\\":\\"Not Covered in APO\\"}]"}
                ]}}}}
                """;
        ExclusionMarkerDetector markers = new ExclusionMarkerDetector(List.of("not covered in apo"), List.of("description"));
        List<SourceRecord> out = new ArrayList<>();
        PariveshProgressParser.Stats st = new PariveshProgressParser(new ObjectMapper(), markers)
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), out::add);
        assertThat(st.works).isEqualTo(1);
        assertThat(out).hasSize(2);
        assertThat(out.get(0).externalId()).isEqualTo(501L);
        assertThat(out.get(0).quantity()).isEqualByComparingTo("1200.5");
        assertThat(out.get(0).notCoveredMarker()).isFalse();
        assertThat(out.get(1).notCoveredMarker()).isTrue();
        assertThat(out.get(0).subActivityId()).isEqualTo(16);
    }
}
