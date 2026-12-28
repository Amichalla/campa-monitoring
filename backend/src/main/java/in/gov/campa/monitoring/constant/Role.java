package in.gov.campa.monitoring.constant;

import java.util.EnumSet;
import java.util.Set;

public enum Role {
    NATIONAL_ADMIN("National Authority"),
    CEO("CEO, National CAMPA"),
    STATE_REVIEWER("State/UT Authority"),
    DFO("DFO / Implementing Agency"),
    FACILITATOR("Portal Facilitator"),
    TEAM_LEAD("Team Lead"),
    GROUND_WORKER("Field Enumerator");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static final Set<Role> NATIONAL = EnumSet.of(NATIONAL_ADMIN, CEO);
    public static final Set<Role> TPME = EnumSet.of(FACILITATOR, TEAM_LEAD, GROUND_WORKER);

    public boolean isNational() {
        return NATIONAL.contains(this);
    }

    public boolean isTpme() {
        return TPME.contains(this);
    }
}
