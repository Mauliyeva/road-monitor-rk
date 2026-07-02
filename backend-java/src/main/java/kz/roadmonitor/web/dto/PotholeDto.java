package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.Pothole;

import java.time.Instant;

public record PotholeDto(
        Long id,
        String source,
        double lat,
        double lon,
        Instant reportedAt,
        String description,
        String photoUrl,
        int severity,
        String status,
        boolean eotinishRequested,
        String eotinishLocalRegNo
) {
    public static PotholeDto from(Pothole p) {
        return new PotholeDto(
                p.getId(), p.getSource().name(), p.getLat(), p.getLon(), p.getReportedAt(),
                p.getDescription(),
                p.getPhotoPath() != null ? "/api/photos/" + p.getPhotoPath() : null,
                p.getSeverity(), p.getStatus().name(),
                p.isEotinishRequested(), p.getEotinishLocalRegNo()
        );
    }
}
