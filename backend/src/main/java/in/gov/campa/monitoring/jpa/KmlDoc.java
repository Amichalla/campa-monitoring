package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * A KML boundary file attached to an APO work activity in PARIVESH (activity_list[].additional_kml_doc[]), downloaded
 * once from the PARIVESH DMS and kept with its parsed geometry so boundaries can be shown and checked for overlaps.
 */
@Entity
@Table(name = "kml_doc", indexes = {
        @Index(name = "ix_kml_work", columnList = "workId"),
        @Index(name = "ix_kml_div", columnList = "divId"),
        @Index(name = "ix_kml_bbox", columnList = "minLat,maxLat"),
        @Index(name = "ix_kml_hash", columnList = "geomHash") })
@Getter
@Setter
public class KmlDoc {
    /** PARIVESH DMS document uuid. */
    @Id
    @Column(length = 64)
    private String uuid;

    @Column(length = 20)
    private String version;

    @Column(length = 400)
    private String name;

    /** PARIVESH document_mapping_id - required by the DMS download call. */
    private Long mappingId;

    @Column(length = 40)
    private String refType;

    /** APO work the file was uploaded against (PARIVESH ref_id = work_id). */
    private Long workId;

    private Long activityId;
    private Integer stateId;
    private Long divId;

    /** OK, EMPTY (no usable geometry) or ERROR (download / parse failed). */
    @Column(length = 10)
    private String status;

    @Column(length = 500)
    private String error;

    /** Original KML text (shown / downloaded as-is). */
    @Lob
    private String content;

    /** Parsed placemarks: name, description, extended data, geometry rings (lat/lng) and per-placemark area. */
    @Lob
    private String featuresJson;

    /** Union of all polygons as WKT (x = longitude, y = latitude) for overlap checks. */
    @Lob
    private String wkt;

    @Column(length = 400)
    private String docTitle;

    private int placemarks;
    private int vertices;
    private Double areaHa;
    private Double perimeterM;
    private Double centroidLat;
    private Double centroidLng;
    private Double minLat;
    private Double minLng;
    private Double maxLat;
    private Double maxLng;

    /** Hash of the normalised polygon geometry: equal hashes = the same boundary uploaded again. */
    @Column(length = 64)
    private String geomHash;

    private Instant fetchedAt;
}
