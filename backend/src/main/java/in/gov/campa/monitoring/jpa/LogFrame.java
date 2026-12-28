package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Editable M&E log frame (activity -> works to be measured -> indicator, 0-5 score band, method, evidence) designed
 * with the drag-and-drop designer. Publishing compiles it into a versioned inspection {@code FormTemplate}.
 */
@Entity
@Table(name = "log_frame")
@Getter
@Setter
public class LogFrame {
    public enum Status { DRAFT, PUBLISHED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 30)
    private String category;

    @Column(length = 2000)
    private String description;

    /** Designer definition: { includeSiteProfile, includeSummary, datasheets, sections[{ id, title, items[] }] }. */
    @Lob
    @Column(nullable = false, length = org.hibernate.Length.LONG32)
    private String definitionJson;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Status status = Status.DRAFT;

    /** Increments on every save. */
    private int version = 1;

    /** Version that was last published. */
    private Integer publishedVersion;

    private Long formTemplateId;
    private Long activityId;

    @Column(length = 20)
    private String source = "DESIGNER";

    private String updatedByName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
