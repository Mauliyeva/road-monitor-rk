package kz.roadmonitor.citizen;

import kz.roadmonitor.domain.Pothole;
import kz.roadmonitor.domain.PotholeSource;
import kz.roadmonitor.domain.PotholeStatus;
import kz.roadmonitor.repository.PotholeRepository;
import kz.roadmonitor.workflow.WarrantyWorkflowService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Приём обращений граждан с карты.
 *
 * Реальная отправка в eOtinish требует межведомственного соглашения с ЦПР ГК РК (см. README) —
 * поэтому вместо вызова внешнего API обращение просто сохраняется локально с флагом
 * {@code eotinishRequested} и локальным регистрационным номером, как попросил заказчик.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CitizenReportService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PotholeRepository potholeRepository;
    private final PhotoStorageService photoStorageService;
    private final WarrantyWorkflowService warrantyWorkflowService;

    @Transactional
    public Pothole submit(CitizenReportRequest req, MultipartFile photo) {
        Pothole p = new Pothole();
        p.setSource(PotholeSource.CITIZEN);
        p.setExternalId(UUID.randomUUID().toString());
        p.setLat(req.lat());
        p.setLon(req.lon());
        p.setDescription(req.description());
        p.setSeverity(Math.max(1, Math.min(5, req.severity())));
        p.setStatus(PotholeStatus.NEW);
        p.setReporterIin(req.iin());
        p.setReporterName(req.fullName());
        p.setReporterPhone(req.phone());
        p.setPhotoPath(photoStorageService.store(photo));

        if (req.sendToEotinish()) {
            p.setEotinishRequested(true);
            p.setEotinishLocalRegNo("EOT-LOCAL-" + (100000 + RANDOM.nextInt(900000)));
        }

        potholeRepository.save(p);
        warrantyWorkflowService.linkPotholeToWarranty(p);

        log.info("зарегистрировано обращение гражданина: pothole {} ({}, {})", p.getId(), p.getLat(), p.getLon());
        return p;
    }
}
