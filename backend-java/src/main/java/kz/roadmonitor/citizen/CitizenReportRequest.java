package kz.roadmonitor.citizen;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Данные формы гражданского обращения (multipart: поля + опциональное фото). */
public record CitizenReportRequest(
        @NotNull Double lat,
        @NotNull Double lon,
        @NotBlank String description,
        @NotBlank String iin,
        String fullName,
        String phone,
        int severity,
        boolean sendToEotinish
) {
}
