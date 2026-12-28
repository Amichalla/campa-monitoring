package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.CampaWorkType;

public interface CampaWorkTypeRepository extends JpaRepository<CampaWorkType, Integer> {
    List<CampaWorkType> findAllByOrderByOrderSeqAsc();
}
