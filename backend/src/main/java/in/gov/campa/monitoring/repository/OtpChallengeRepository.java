package in.gov.campa.monitoring.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.OtpChallenge;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, Long> {
    Optional<OtpChallenge> findFirstByPurposeAndRefIdAndUserIdAndConsumedFalseOrderByCreatedAtDesc(String purpose, Long refId,
            Long userId);
}
