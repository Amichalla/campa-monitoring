package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Cached Bhashini translation of one UI/content string into one language. */
@Entity
@Table(name = "translation_cache",
        uniqueConstraints = @UniqueConstraint(name = "uk_translation_lang_hash", columnNames = { "lang", "source_hash" }),
        indexes = @Index(name = "ix_translation_lang", columnList = "lang"))
public class TranslationEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String lang;

    /** SHA-256 of the English source text (hex). */
    @Column(name = "source_hash", nullable = false, length = 64)
    private String sourceHash;

    @Column(name = "source_text", nullable = false, columnDefinition = "TEXT")
    private String sourceText;

    @Column(name = "target_text", nullable = false, columnDefinition = "TEXT")
    private String targetText;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public TranslationEntry() {}

    public TranslationEntry(String lang, String sourceHash, String sourceText, String targetText) {
        this.lang = lang;
        this.sourceHash = sourceHash;
        this.sourceText = sourceText;
        this.targetText = targetText;
    }

    public Long getId() { return id; }
    public String getLang() { return lang; }
    public String getSourceHash() { return sourceHash; }
    public String getSourceText() { return sourceText; }
    public String getTargetText() { return targetText; }
    public Instant getCreatedAt() { return createdAt; }
}
