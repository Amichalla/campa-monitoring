package in.gov.campa.monitoring.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.KmlLand;

public interface KmlLandRepository extends JpaRepository<KmlLand, String> {
}
