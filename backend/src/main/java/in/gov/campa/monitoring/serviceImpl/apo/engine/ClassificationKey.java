package in.gov.campa.monitoring.serviceImpl.apo.engine;

/**
 * Complete four-level classification of a progress record. In exclusion patterns a null component is a wildcard;
 * inclusion keys are always fully specified.
 */
public record ClassificationKey(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId) {

    public boolean isComplete() {
        return activityId != null && subActivityId != null && workTypeId != null && activityTypeId != null;
    }

    /** Wildcard mask bits: 8 = activity, 4 = sub-activity, 2 = work type, 1 = activity type (bit set = specified). */
    public int mask() {
        return (activityId != null ? 8 : 0) | (subActivityId != null ? 4 : 0) | (workTypeId != null ? 2 : 0)
                | (activityTypeId != null ? 1 : 0);
    }

    /** Projection of this (complete) key onto a wildcard mask. */
    public ClassificationKey project(int mask) {
        return new ClassificationKey((mask & 8) != 0 ? activityId : null, (mask & 4) != 0 ? subActivityId : null,
                (mask & 2) != 0 ? workTypeId : null, (mask & 1) != 0 ? activityTypeId : null);
    }

    @Override
    public String toString() {
        return s(activityId) + " | " + s(subActivityId) + " | " + s(workTypeId) + " | " + s(activityTypeId);
    }

    private static String s(Object o) {
        return o == null ? "*" : o.toString();
    }
}
