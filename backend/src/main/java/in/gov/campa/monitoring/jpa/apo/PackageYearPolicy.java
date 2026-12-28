package in.gov.campa.monitoring.jpa.apo;

import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * One inclusive activity-age range of a package for a work category, e.g. PLANTATION / PACKAGE_2 / [5,5]. A null
 * {@code ageTo} is open-ended (CIVIL_OTHER PACKAGE_2 = [6, null] = "more than 5 years").
 */
@Entity
@Table(name = "package_year_policies",
        indexes = @Index(name = "ix_year_policy_version", columnList = "policyVersionId, workCategory, packageType"))
@Getter
@Setter
public class PackageYearPolicy {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long policyVersionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkCategory workCategory;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PackageType packageType;

    @Column(nullable = false)
    private Integer ageFrom;

    private Integer ageTo;
}
