package kz.roadmonitor.repository;

import kz.roadmonitor.domain.TicketStatus;
import kz.roadmonitor.domain.WarrantyTicket;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface WarrantyTicketRepository extends JpaRepository<WarrantyTicket, Long> {

    Optional<WarrantyTicket> findFirstByPotholeIdAndStatusIn(Long potholeId, List<TicketStatus> statuses);

    List<WarrantyTicket> findByStatusInAndDeadlineBefore(List<TicketStatus> statuses, Instant now);

    List<WarrantyTicket> findByStatus(TicketStatus status);
}
