package in.gov.campa.monitoring.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import in.gov.campa.monitoring.jpa.KmlDoc;

public interface KmlDocRepository extends JpaRepository<KmlDoc, String> {

    /** Parsed boundaries whose bounding box touches the given one (candidates for an overlap check). */
    @Query("select d from KmlDoc d where d.status = 'OK' and d.uuid <> :uuid and d.minLat <= :maxLat and d.maxLat >= :minLat"
            + " and d.minLng <= :maxLng and d.maxLng >= :minLng")
    List<KmlDoc> candidates(@Param("uuid") String uuid, @Param("minLat") double minLat, @Param("maxLat") double maxLat,
            @Param("minLng") double minLng, @Param("maxLng") double maxLng);

    /** Uuids already downloaded (failed downloads count again once {@code retryAfter} has passed). */
    @Query("select d.uuid from KmlDoc d where d.uuid in :ids and (d.status <> 'ERROR' or d.fetchedAt > :retryAfter)")
    List<String> known(@Param("ids") Collection<String> ids, @Param("retryAfter") Instant retryAfter);

    long countByStatus(String status);
}
