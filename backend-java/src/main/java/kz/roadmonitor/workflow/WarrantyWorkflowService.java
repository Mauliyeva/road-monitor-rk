package kz.roadmonitor.workflow;

import kz.roadmonitor.domain.*;
import kz.roadmonitor.repository.*;
import kz.roadmonitor.util.GeoUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Движок состояний гарантийных заявок:
 *  1. Новая яма -> проверяем, лежит ли она на участке дороги с действующей гарантией
 *     (в радиусе {@link #SEGMENT_MATCH_RADIUS_M} метров от полилинии сегмента).
 *  2. Если да -> создаём WarrantyTicket в статусе OPEN.
 *  3. Инспектор переводит в IN_PROGRESS / RESOLVED вручную (см. WarrantyTicketController).
 *  4. Просроченные тикеты (deadline прошёл, статус не RESOLVED) переводятся в OVERDUE
 *     и по ним автоматически формируется PretrialClaim.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WarrantyWorkflowService {

    private static final double SEGMENT_MATCH_RADIUS_M = 20.0;
    private static final int DEFAULT_RESOLUTION_DAYS = 10;
    private static final List<TicketStatus> OPEN_LIKE = List.of(TicketStatus.OPEN, TicketStatus.IN_PROGRESS, TicketStatus.OVERDUE);

    private final RoadSegmentRepository segmentRepository;
    private final WarrantyTicketRepository ticketRepository;
    private final PretrialClaimRepository claimRepository;

    /** Пытается связать яму с гарантийным участком. Возвращает созданный тикет, либо пусто. */
    @Transactional
    public Optional<WarrantyTicket> linkPotholeToWarranty(Pothole pothole) {
        if (ticketRepository.findFirstByPotholeIdAndStatusIn(pothole.getId(), OPEN_LIKE).isPresent()) {
            return Optional.empty();
        }

        RoadSegment bestSegment = null;
        double bestDist = Double.MAX_VALUE;

        for (RoadSegment segment : segmentRepository.findAll()) {
            Contract contract = segment.getContract();
            if (contract == null || !contract.isUnderWarranty()) continue;
            List<RoadSegmentPoint> pts = segment.getPoints();
            if (pts.size() < 2) continue;

            for (int i = 0; i < pts.size() - 1; i++) {
                RoadSegmentPoint a = pts.get(i), b = pts.get(i + 1);
                double d = GeoUtils.distanceToSegmentMeters(pothole.getLat(), pothole.getLon(), a.getLat(), a.getLon(), b.getLat(), b.getLon());
                if (d < bestDist) {
                    bestDist = d;
                    bestSegment = segment;
                }
            }
        }

        if (bestSegment == null || bestDist > SEGMENT_MATCH_RADIUS_M) {
            log.debug("pothole {} не на гарантийном участке (ближайший {} м)", pothole.getId(), bestDist);
            return Optional.empty();
        }

        Contract contract = bestSegment.getContract();
        WarrantyTicket ticket = new WarrantyTicket();
        ticket.setPothole(pothole);
        ticket.setSegment(bestSegment);
        ticket.setContract(contract);
        ticket.setDeadline(computeDeadline(contract.getResolutionDays()));
        ticket.setStatus(TicketStatus.OPEN);
        ticketRepository.save(ticket);

        log.info("создан тикет {} по яме {} на участке '{}' (deadline={})",
                ticket.getId(), pothole.getId(), bestSegment.getStreetName(), ticket.getDeadline());
        return Optional.of(ticket);
    }

    private Instant computeDeadline(int resolutionDays) {
        int days = resolutionDays > 0 ? resolutionDays : DEFAULT_RESOLUTION_DAYS;
        ZonedDateTime d = ZonedDateTime.now(ZoneOffset.UTC);
        int added = 0;
        while (added < days) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                added++;
            }
        }
        return d.toInstant();
    }

    /** Запускается по расписанию: переводит просроченные тикеты в OVERDUE и создаёт претензии. */
    @Transactional
    public int processOverdueTickets() {
        List<WarrantyTicket> overdue = ticketRepository.findByStatusInAndDeadlineBefore(
                List.of(TicketStatus.OPEN, TicketStatus.IN_PROGRESS), Instant.now());

        for (WarrantyTicket ticket : overdue) {
            ticket.setStatus(TicketStatus.OVERDUE);
            ticketRepository.save(ticket);
            generatePretrialClaim(ticket);
        }
        if (!overdue.isEmpty()) {
            log.warn("в OVERDUE переведено {} тикетов", overdue.size());
        }
        return overdue.size();
    }

    private void generatePretrialClaim(WarrantyTicket ticket) {
        if (claimRepository.findByTicketId(ticket.getId()).isPresent()) return;

        Contract contract = ticket.getContract();
        long daysOverdue = Math.max(1, java.time.Duration.between(ticket.getDeadline(), Instant.now()).toDays());
        BigDecimal penalty = contract.getTotalSum()
                .multiply(BigDecimal.valueOf(0.001))
                .multiply(BigDecimal.valueOf(daysOverdue))
                .setScale(2, RoundingMode.HALF_UP);

        String claimNumber = "RM-" + java.time.Year.now() + "-" + String.format("%06d", ticket.getId());

        PretrialClaim claim = new PretrialClaim();
        claim.setTicket(ticket);
        claim.setClaimNumber(claimNumber);
        claim.setAmountClaimed(penalty);
        claim.setDaysOverdue((int) daysOverdue);
        claim.setDocumentHtml(ClaimDocumentRenderer.render(ticket, penalty, daysOverdue, claimNumber));
        claimRepository.save(claim);

        log.info("сгенерирована претензия {} по тикету {} на сумму {}", claimNumber, ticket.getId(), penalty);
    }
}
