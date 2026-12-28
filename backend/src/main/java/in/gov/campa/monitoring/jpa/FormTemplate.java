package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Dynamic inspection form. Every edit creates a new version so submitted inspections keep the
 * schema they were captured with.
 */
@Entity
@Table(name = "form_template")
@Getter
@Setter
public class FormTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Stable id shared by all versions of the same form. */
    @Column(nullable = false, length = 60)
    private String formKey;

    private int version = 1;

    @ManyToOne(fetch = FetchType.EAGER)
    @JsonIgnoreProperties({ "hibernateLazyInitializer" })
    private Activity activity;

    @Column(nullable = false)
    private String name;

    @Column(length = 2000)
    private String description;

    @Lob
    @Column(nullable = false, length = org.hibernate.Length.LONG32)
    private String schemaJson;

    /** Only the latest version is current. */
    private boolean current = true;
    private boolean published = true;

    private String createdByName;
    private Instant createdAt = Instant.now();
}
