package in.gov.campa.monitoring.constant;

public final class ReportEnums {
    private ReportEnums() {
    }

    public enum ReportType {
        MID_TERM("Mid-term / Half-yearly Report"), FINAL("Final Report");

        private final String label;

        ReportType(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public enum ReportStatus { UPLOADED, RETURNED, APPROVED }
}
