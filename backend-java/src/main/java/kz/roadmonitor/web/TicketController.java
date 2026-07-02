package kz.roadmonitor.web;

import jakarta.persistence.EntityNotFoundException;
import kz.roadmonitor.domain.TicketStatus;
import kz.roadmonitor.domain.WarrantyTicket;
import kz.roadmonitor.repository.WarrantyTicketRepository;
import kz.roadmonitor.web.dto.TicketDto;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/** Заявки подрядчикам: список + смена статуса инспектором. */
@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final WarrantyTicketRepository ticketRepository;

    @GetMapping
    public List<TicketDto> list(@RequestParam(required = false) TicketStatus status) {
        List<WarrantyTicket> tickets = status != null
                ? ticketRepository.findByStatus(status)
                : ticketRepository.findAll();
        return tickets.stream().map(TicketDto::from).toList();
    }

    @PatchMapping("/{id}/status")
    @Transactional
    public TicketDto updateStatus(@PathVariable Long id, @RequestBody UpdateStatusRequest req) {
        WarrantyTicket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Тикет %d не найден".formatted(id)));

        ticket.setStatus(req.status());
        if (req.status() == TicketStatus.RESOLVED) {
            ticket.setResolvedAt(Instant.now());
        }
        if (req.inspector() != null) {
            ticket.setAssignedInspector(req.inspector());
        }
        if (req.notes() != null) {
            ticket.setNotes(req.notes());
        }
        return TicketDto.from(ticketRepository.save(ticket));
    }

    public record UpdateStatusRequest(TicketStatus status, String inspector, String notes) {
    }
}
