package kz.roadmonitor.repository;

import kz.roadmonitor.domain.PretrialClaim;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PretrialClaimRepository extends JpaRepository<PretrialClaim, Long> {
    Optional<PretrialClaim> findByTicketId(Long ticketId);
}
