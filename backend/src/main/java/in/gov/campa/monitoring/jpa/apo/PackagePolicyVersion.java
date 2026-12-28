package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Immutable version of the package year policies; the newest version is the current one. */
@Entity
@Table(name = "package_policy_versions")
@Getter
@Setter
public class PackagePolicyVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 1000)
    private String description;

    private Long createdBy;
    private Instant createdAt = Instant.now();
}
