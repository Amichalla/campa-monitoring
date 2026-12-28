package in.gov.campa.monitoring.service.apo;

import java.io.InputStream;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ActivityTypeOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.Option;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SubActivityOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.WorkTypeOption;
import in.gov.campa.monitoring.serviceImpl.apo.engine.FilterPipeline.ObservedClassification;

/** Four-level classification masters mapped explicitly onto the PARIVESH hierarchy. */
public interface ClassificationService {

    /** Display names of all four levels (masters are small: hundreds of rows). */
    record Names(Map<Integer, String> activities, Map<Integer, String> subActivities, Map<Integer, String> workTypes,
            Map<Long, String> activityTypes) {
        public String activity(Integer id) { return id == null ? null : activities.get(id); }
        public String subActivity(Integer id) { return id == null ? null : subActivities.get(id); }
        public String workType(Integer id) { return id == null ? null : workTypes.get(id); }
        public String activityType(Long id) { return id == null ? null : activityTypes.get(id); }
    }

    List<Option> activities();

    List<SubActivityOption> subActivities(Collection<Integer> activityIds);

    List<WorkTypeOption> workTypes(Collection<Integer> subActivityIds);

    List<ActivityTypeOption> activityTypes(Collection<Integer> subActivityIds, Collection<Integer> workTypeIds);

    Names names();

    /** normalized activity_name -> activity_type_master.id, used by the sync filter. */
    Map<String, Long> activityTypeIdsByNormalizedName();

    /** True when the activity type is placed under the sub-activity for the work type (or for any work type). */
    boolean isValidCombination(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId);

    /** In-memory view of the valid hierarchy below the given sub-activities (for bulk validation and previews). */
    Structure structure(Collection<Integer> subActivityIds);

    /** Valid hierarchy: sub-activity parent, (sub, work type) pairs, activity-type placements (work type 0 = any). */
    final class Structure {
        private final Map<Integer, Integer> subToActivity;
        private final java.util.Set<Long> pairs;
        /** (sub, work type) -> activity types placed there; work type 0 = placed for every work type of the sub. */
        private final Map<Long, java.util.Set<Long>> typesByPair;

        public Structure(Map<Integer, Integer> subToActivity, java.util.Set<Long> pairs, Map<Long, java.util.Set<Long>> typesByPair) {
            this.subToActivity = subToActivity;
            this.pairs = pairs;
            this.typesByPair = typesByPair;
        }

        public static long pair(int sub, int workType) {
            return ((long) sub << 32) | (workType & 0xffffffffL);
        }

        private boolean placed(long activityType, int sub, int workType) {
            java.util.Set<Long> s = typesByPair.get(pair(sub, workType));
            return s != null && s.contains(activityType);
        }

        /** Activity types valid under (sub, work type), including those placed for any work type. */
        public java.util.Set<Long> typesAt(int sub, int workType) {
            java.util.Set<Long> out = new java.util.TreeSet<>(typesByPair.getOrDefault(pair(sub, workType), java.util.Set.of()));
            out.addAll(typesByPair.getOrDefault(pair(sub, 0), java.util.Set.of()));
            return out;
        }

        public boolean subBelongs(Integer activityId, Integer subActivityId) {
            return activityId != null && activityId.equals(subToActivity.get(subActivityId));
        }

        public boolean hasPair(int sub, int workType) {
            return workType != 0 && pairs.contains(pair(sub, workType));
        }

        public boolean isValid(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId) {
            if (activityId == null || subActivityId == null || workTypeId == null || activityTypeId == null) return false;
            return subBelongs(activityId, subActivityId) && hasPair(subActivityId, workTypeId)
                    && (placed(activityTypeId, subActivityId, workTypeId) || placed(activityTypeId, subActivityId, 0));
        }

        /** Explanation of why a combination is invalid, or null when valid. */
        public String whyInvalid(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId) {
            if (!subBelongs(activityId, subActivityId)) return "sub-activity " + subActivityId + " does not belong to activity " + activityId;
            if (workTypeId == null || !hasPair(subActivityId, workTypeId)) return "work type " + workTypeId + " is not used under sub-activity " + subActivityId;
            if (!isValid(activityId, subActivityId, workTypeId, activityTypeId))
                return "activity type " + activityTypeId + " is not placed under sub-activity " + subActivityId + " / work type " + workTypeId;
            return null;
        }
    }

    /** Idempotently imports the PARIVESH CAMPA activity tree snapshot ({workTypes, headings, subActivities, activities}). */
    int importTree(InputStream tree) throws java.io.IOException;

    /** Idempotently records classification values seen in PARIVESH data (metadata only). Returns new placements. */
    int registerObserved(Collection<ObservedClassification> observed, MasterSource source);
}
