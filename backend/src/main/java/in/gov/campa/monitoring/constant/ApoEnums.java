package in.gov.campa.monitoring.constant;

/** Enumerations of the APO rule / synchronisation / package engine. */
public final class ApoEnums {
    private ApoEnums() {}

    /** Package-policy family of an approved classification combination. */
    public enum WorkCategory { PLANTATION, CIVIL_OTHER }

    public enum PackageType { PACKAGE_1, PACKAGE_2 }

    /** Background job lifecycle (sync and package generation). */
    public enum JobStatus { PENDING, RUNNING, COMPLETED, FAILED }

    /** How a classification master value became known. */
    public enum MasterSource { TREE, DISCOVERED, MANUAL }

    /** Result of mapping one approved reference row onto PARIVESH classification ids. */
    public enum ResolutionStatus { RESOLVED, PARTIAL, UNRESOLVED, NEEDS_CATEGORY, EXCLUDED }

    /**
     * Lifecycle of a locally stored progress record. STALE = not delivered as an eligible record by the latest complete
     * state sync (deleted / reclassified in PARIVESH, or no longer covered by any rule); stale rows are never packaged.
     */
    public enum SourceStatus { ACTIVE, STALE }

    public enum PackageStatus { GENERATING, COMPLETED, FAILED }

    public enum RuleChangeType { CREATE, UPDATE, ACTIVATE, DEACTIVATE, EXCLUSION_ADD, EXCLUSION_RETIRE, BOOTSTRAP }
}
