package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Cached land-use analysis of a KML boundary (OpenStreetMap features found inside / near it). */
@Entity
@Table(name = "kml_land")
@Getter
@Setter
public class KmlLand {
    @Id
    @Column(length = 64)
    private String uuid;

    /** Result JSON (KmlLandService.Land without the runtime status). */
    @Lob
    private String json;

    @Column(length = 200)
    private String source;

    private Instant fetchedAt;
}
