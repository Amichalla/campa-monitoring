package in.gov.campa.monitoring.repository.apo;

import java.util.List;
import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.ReferenceClassificationMapping;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReferenceClassificationMappingRepository extends JpaRepository<ReferenceClassificationMapping, Long> {
    Optional<ReferenceClassificationMapping> findByReferenceCode(String referenceCode);

    List<ReferenceClassificationMapping> findAllByOrderByReferenceCodeAsc();
}
