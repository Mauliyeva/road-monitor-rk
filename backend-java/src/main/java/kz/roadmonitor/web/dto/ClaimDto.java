package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.PretrialClaim;

import java.math.BigDecimal;
import java.time.Instant;

public record ClaimDto(
        Long id,
        Long ticketId,
        String claimNumber,
        Instant createdAt,
        String status,
        BigDecimal amountClaimed,
        int daysOverdue,
        String documentHtml
) {
    public static ClaimDto from(PretrialClaim c) {
        return new ClaimDto(
                c.getId(), c.getTicket().getId(), c.getClaimNumber(), c.getCreatedAt(),
                c.getStatus().name(), c.getAmountClaimed(), c.getDaysOverdue(), c.getDocumentHtml()
        );
    }
}
