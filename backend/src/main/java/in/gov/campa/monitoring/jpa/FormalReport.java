package in.gov.campa.monitoring.jpa;

import java.time.Instant;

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

import in.gov.campa.monitoring.constant.ReportEnums.ReportStatus;
import in.gov.campa.monitoring.constant.ReportEnums.ReportType;

/** Versioned scanned PDF report (Mid-term / Final) with its own State review workflow (BRD §4.7). */
@Entity
@Table(name = "formal_report", indexes = @Index(name = "ix_report_pkg", columnList = "packageId"))
@Getter
@Setter
public class FormalReport {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long packageId;

    @Enumerated(EnumType.STRING)
    @Column(length = 10, nullable = false)
    private ReportType type;

    private int version = 1;

    @Column(nullable = false)
    private Long attachmentId;

    private String fileName;
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(length = 10, nullable = false)
    private ReportStatus status = ReportStatus.UPLOADED;

    private String uploadedByName;
    private Instant uploadedAt = Instant.now();
    private String reviewedByName;
    private Instant reviewedAt;

    @Column(length = 2000)
    private String remarks;
}
