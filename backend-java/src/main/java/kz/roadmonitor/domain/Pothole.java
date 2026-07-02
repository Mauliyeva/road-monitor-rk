package kz.roadmonitor.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Отметка дефекта дорожного покрытия — от 2GIS, гражданина или инспектора. */
@Entity
@Table(name = "potholes", uniqueConstraints = @UniqueConstraint(columnNames = {"source", "external_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Pothole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PotholeSource source;

    /** ID в исходной системе, для дедупликации. Для CITIZEN/INSPECTOR — генерируется локально. */
    @Column(name = "external_id")
    private String externalId;

    @Column(nullable = false)
    private double lat;

    @Column(nullable = false)
    private double lon;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt = Instant.now();

    @Column(columnDefinition = "text")
    private String description;

    /** Локальный путь к загруженному фото (вместо внешнего хранилища для простоты). */
    @Column(name = "photo_path")
    private String photoPath;

    @Column
    private int severity = 3;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PotholeStatus status = PotholeStatus.NEW;

    @Column(name = "reporter_iin")
    private String reporterIin;

    @Column(name = "reporter_name")
    private String reporterName;

    @Column(name = "reporter_phone")
    private String reporterPhone;

    /**
     * Вместо реальной интеграции с eOtinish (требует межведомственного соглашения) —
     * заявка гражданина просто сохраняется локально с этим флагом и регистрационным номером.
     */
    @Column(name = "eotinish_requested")
    private boolean eotinishRequested;

    @Column(name = "eotinish_local_reg_no")
    private String eotinishLocalRegNo;
}
