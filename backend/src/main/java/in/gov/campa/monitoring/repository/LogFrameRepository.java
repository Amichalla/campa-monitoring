package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.LogFrame;

public interface LogFrameRepository extends JpaRepository<LogFrame, Long> {
    List<LogFrame> findAllByOrderByCategoryAscCodeAsc();

    Optional<LogFrame> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);
}
