package in.gov.campa.monitoring.constant;

/** Site-level status vocabularies (BRD §8). */
public final class SiteEnums {
    private SiteEnums() {
    }

    public enum SiteStatus { NOT_STARTED, DRAFT, COMPLETED, UNABLE_TO_VISIT }

    public enum SyncStatus { PENDING_SYNC, SYNCING, SYNCED, SYNC_FAILED }

    public enum EvidenceStatus { VALID, OUTSIDE_BOUNDARY, REJECTED }

    /** Stratum the site was drawn from by the random selection. */
    public enum Stratum { ICME, NON_ICME, POOL }
}
