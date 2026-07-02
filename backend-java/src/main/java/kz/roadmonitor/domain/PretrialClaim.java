package kz.roadmonitor.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Досудебная претензия, автоматически создаваемая при просрочке гарантийной заявки. */
@Entity
@Table(name = "pretrial_claims")
@Getter
@Setter
@NoArgsConstructor
public class PretrialClaim {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ticket_id", nullable = false, unique = true)
    private WarrantyTicket ticket;

    @Column(name = "claim_number", unique = true, nullable = false)
    private String claimNumber;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClaimStatus status = ClaimStatus.DRAFT;

    @Column(name = "amount_claimed", precision = 18, scale = 2)
    private BigDecimal amountClaimed;

    @Column(name = "days_overdue")
    private int daysOverdue;

    /** Сгенерированный текст претензии (HTML) — вместо PDF-пайплайна для простоты. */
    @Column(name = "document_html", columnDefinition = "text")
    private String documentHtml;

    @Column(name = "sent_at")
    private Instant sentAt;
}
