package kz.roadmonitor.web;

import kz.roadmonitor.citizen.CitizenReportRequest;
import kz.roadmonitor.citizen.CitizenReportService;
import kz.roadmonitor.domain.Pothole;
import kz.roadmonitor.web.dto.PotholeDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Гражданская форма: отметка дефекта на карте + фото + опциональная "отправка через eOtinish". */
@RestController
@RequestMapping("/api/citizen")
@RequiredArgsConstructor
public class CitizenController {

    private final CitizenReportService citizenReportService;

    @PostMapping(value = "/reports", consumes = "multipart/form-data")
    public PotholeDto submit(
            @RequestParam double lat,
            @RequestParam double lon,
            @RequestParam String description,
            @RequestParam String iin,
            @RequestParam(required = false) String fullName,
            @RequestParam(required = false) String phone,
            @RequestParam(defaultValue = "3") int severity,
            @RequestParam(defaultValue = "false") boolean sendToEotinish,
            @RequestParam(required = false) MultipartFile photo
    ) {
        CitizenReportRequest req = new CitizenReportRequest(lat, lon, description, iin, fullName, phone, severity, sendToEotinish);
        Pothole saved = citizenReportService.submit(req, photo);
        return PotholeDto.from(saved);
    }
}
