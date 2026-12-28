package in.gov.campa.monitoring.constant;

/** Package lifecycle exactly as listed in BRD §8 (status definitions). */
public enum PackageStatus {
    ASSIGNED("Assigned"),
    NOT_INITIATED("Not Initiated"),
    INITIATED("Initiated"),
    IN_PROGRESS("Field Monitoring in Progress"),
    ONLINE_SUBMITTED("Online Data Submitted"),
    MID_TERM_UPLOADED("Half-yearly Report Uploaded"),
    MID_TERM_RETURNED("Half-yearly Report Returned"),
    MID_TERM_APPROVED("Half-yearly Report Approved"),
    FINAL_UPLOADED("Final Report Uploaded"),
    FINAL_RETURNED("Final Report Returned"),
    FINAL_APPROVED("Final Report Approved"),
    CLOSED("Closed");

    private final String label;

    PackageStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Locations are revealed (to the TPM&E entity and State only) once the package is initiated. */
    public boolean locationsRevealed() {
        return ordinal() >= INITIATED.ordinal();
    }

    /** Field data can be captured only between initiation and online submission. */
    public boolean fieldWorkOpen() {
        return this == INITIATED || this == IN_PROGRESS;
    }

    public boolean readOnly() {
        return this == CLOSED;
    }
}
