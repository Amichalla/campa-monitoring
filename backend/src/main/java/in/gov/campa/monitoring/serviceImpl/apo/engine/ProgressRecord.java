package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;

/** A source record that passed exclusion and inclusion checks: the row written by the bulk upsert. */
public record ProgressRecord(long externalProgressId, long workId, String workCode, int stateId, Integer divId,
        String divisionName, int activityId, int subActivityId, int workTypeId, long activityTypeId, String activityName,
        String originalFinancialYear, int originalFyStart, WorkCategory workCategory, long ruleCombinationId,
        BigDecimal quantity, BigDecimal costing, BigDecimal fundNationalCampa, BigDecimal utilisedFund,
        BigDecimal approvedPhysicalHa, BigDecimal activityCarriedOutHa, String contentHash) {

    public static ProgressRecord of(SourceRecord s, int stateId, ClassificationKey key, FinancialYear fy,
            RuleSnapshot.MatchedRule rule) {
        String activityName = cut(ClassificationNormalizer.clean(s.activityTypeName()), 500);
        String division = cut(s.divisionName(), 200);
        String workCode = cut(s.workCode(), 60);
        String hash = sha256(s.externalId(), s.workId(), workCode, stateId, s.divId(), division, key.activityId(),
                key.subActivityId(), key.workTypeId(), key.activityTypeId(), activityName, fy, rule.category(),
                rule.combinationId(), s.quantity(), s.costing(), s.fundNationalCampa(), s.utilisedFund(),
                s.approvedPhysicalHa(), s.activityCarriedOutHa());
        return new ProgressRecord(s.externalId(), s.workId(), workCode, stateId, s.divId(), division, key.activityId(),
                key.subActivityId(), key.workTypeId(), key.activityTypeId(), activityName, fy.toString(), fy.startYear(),
                rule.category(), rule.combinationId(), s.quantity(), s.costing(), s.fundNationalCampa(), s.utilisedFund(),
                s.approvedPhysicalHa(), s.activityCarriedOutHa(), hash);
    }

    /** Field-order-stable SHA-256; numbers use their plain form without trailing zeros so 1.0 and 1 hash alike. */
    static String sha256(Object... parts) {
        StringBuilder sb = new StringBuilder(256);
        for (Object p : parts) {
            if (p instanceof BigDecimal d) sb.append(d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString());
            else sb.append(p == null ? "\u2400" : p.toString());
            sb.append('\u001F');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
