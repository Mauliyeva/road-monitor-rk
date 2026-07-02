package kz.roadmonitor.goszakup;

import kz.roadmonitor.domain.Contract;
import kz.roadmonitor.domain.ContractStatus;
import kz.roadmonitor.domain.RoadSegment;
import kz.roadmonitor.gis2.GeoPoint;
import kz.roadmonitor.gis2.TwoGisClient;
import kz.roadmonitor.repository.ContractRepository;
import kz.roadmonitor.util.GeoUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * ETL: скраппинг goszakup -> геокодирование улицы через 2GIS -> сохранение Contract + RoadSegment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractSyncService {

    private final GoszakupScraperService scraperService;
    private final TwoGisClient twoGisClient;
    private final ContractRepository contractRepository;

    /** Небольшое фиксированное смещение (~120м), чтобы у геокодированной точки улицы был видимый на карте отрезок. */
    private static final double SEGMENT_HALF_LENGTH_DEG = 0.0006;

    @Transactional
    public SyncResult syncAstanaAsphaltContracts(int months) {
        List<ScrapedContract> scraped = scraperService.scrapeAstanaAsphaltContracts(months);

        int created = 0, updated = 0, geocoded = 0;
        for (ScrapedContract sc : scraped) {
            Contract contract = contractRepository.findByGzContractId(sc.getGzContractId())
                    .orElseGet(Contract::new);
            boolean isNew = contract.getId() == null;

            contract.setGzContractId(sc.getGzContractId());
            contract.setContractNumber(sc.getContractNumber());
            contract.setSignDate(sc.getSignDate());
            contract.setCustomerName(sc.getCustomerName());
            contract.setSupplierName(sc.getSupplierName());
            contract.setTotalSum(sc.getTotalSum());
            contract.setSourceUrl(sc.getSourceUrl());
            contract.setStatus(mapStatus(sc.getStatusText()));

            GoszakupContractDetail detail = scraperService.fetchDetail(sc.getSourceUrl());
            if (detail != null) {
                contract.setDescription(detail.getDescriptionRu());
                if (detail.getEndDate() != null) {
                    contract.setEndDate(detail.getEndDate());
                }
            }

            contractRepository.save(contract);
            if (isNew) created++; else updated++;

            if (isNew && contract.getSegments().isEmpty() && detail != null && detail.getDescriptionRu() != null) {
                String street = StreetNameExtractor.extractFirst(detail.getDescriptionRu());
                if (street != null) {
                    GeoPoint point = twoGisClient.geocodeStreet(street + ", Астана");
                    if (point != null) {
                        addSyntheticSegment(contract, street, point);
                        geocoded++;
                    } else {
                        log.info("Не удалось геокодировать улицу '{}' для договора {}", street, sc.getGzContractId());
                    }
                }
            }
        }

        log.info("goszakup sync: новых {}, обновлено {}, геокодировано сегментов {}", created, updated, geocoded);
        return new SyncResult(scraped.size(), created, updated, geocoded);
    }

    /**
     * 2GIS геокодирование улицы даёт одну точку (представительный центр улицы), а не полилинию
     * фактического участка работ — точная геопривязка требует ручной верификации (см. README).
     * Строим короткий видимый отрезок вокруг этой точки, чтобы показать его на карте.
     */
    private void addSyntheticSegment(Contract contract, String street, GeoPoint point) {
        RoadSegment segment = new RoadSegment();
        segment.setContract(contract);
        segment.setStreetName(street);
        segment.addPoint(point.lat() - SEGMENT_HALF_LENGTH_DEG, point.lon() - SEGMENT_HALF_LENGTH_DEG);
        segment.addPoint(point.lat() + SEGMENT_HALF_LENGTH_DEG, point.lon() + SEGMENT_HALF_LENGTH_DEG);
        int lengthM = (int) GeoUtils.distanceMeters(
                point.lat() - SEGMENT_HALF_LENGTH_DEG, point.lon() - SEGMENT_HALF_LENGTH_DEG,
                point.lat() + SEGMENT_HALF_LENGTH_DEG, point.lon() + SEGMENT_HALF_LENGTH_DEG);
        segment.setLengthM(lengthM);
        contract.getSegments().add(segment);
    }

    private static ContractStatus mapStatus(String statusText) {
        if (statusText == null) return ContractStatus.ACTIVE;
        String s = statusText.toLowerCase();
        if (s.contains("исполнен")) return ContractStatus.COMPLETED;
        if (s.contains("расторгнут")) return ContractStatus.TERMINATED;
        return ContractStatus.ACTIVE;
    }

    public record SyncResult(int scraped, int created, int updated, int geocoded) {
    }
}
