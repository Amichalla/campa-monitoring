package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import in.gov.campa.monitoring.jpa.AuditLog;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    @Query("""
            select a from AuditLog a
            where (:state is null or lower(a.stateName) = lower(:state))
              and (:objectType is null or a.objectType = :objectType)
              and (:objectId is null or a.objectId = :objectId)
              and (:q is null or lower(a.action) like lower(concat('%', :q, '%'))
                   or lower(a.details) like lower(concat('%', :q, '%'))
                   or lower(a.actorName) like lower(concat('%', :q, '%'))
                   or lower(a.entityName) like lower(concat('%', :q, '%')))
            order by a.at desc
            """)
    List<AuditLog> search(@Param("state") String state, @Param("objectType") String objectType,
            @Param("objectId") Long objectId, @Param("q") String q, Pageable page);
}
