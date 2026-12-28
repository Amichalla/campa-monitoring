package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.OutboundMessage;

public interface OutboundMessageRepository extends JpaRepository<OutboundMessage, Long> {
    List<OutboundMessage> findAllByOrderByCreatedAtDesc(Pageable page);

    List<OutboundMessage> findByRecipientUserIdOrderByCreatedAtDesc(Long userId, Pageable page);
}
