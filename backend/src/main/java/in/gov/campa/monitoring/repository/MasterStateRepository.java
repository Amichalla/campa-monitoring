package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.MasterState;

public interface MasterStateRepository extends JpaRepository<MasterState, Integer> {
    List<MasterState> findByActiveTrueOrderByNameAsc();
}
