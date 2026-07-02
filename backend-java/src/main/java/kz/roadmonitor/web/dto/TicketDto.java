package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.WarrantyTicket;

import java.time.Instant;

public record TicketDto(
        Long id,
        Long potholeId,
        Long contractId,
        Long segmentId,
        String streetName,
        String supplierName,
        Instant createdAt,
        Instant deadline,
        String status,
        String assignedInspector,
        Instant resolvedAt
) {
    public static TicketDto from(WarrantyTicket t) {
        return new TicketDto(
                t.getId(),
                t.getPothole().getId(),
                t.getContract().getId(),
                t.getSegment().getId(),
                t.getSegment().getStreetName(),
                t.getContract().getSupplierName(),
                t.getCreatedAt(), t.getDeadline(), t.getStatus().name(),
                t.getAssignedInspector(), t.getResolvedAt()
        );
    }
}
