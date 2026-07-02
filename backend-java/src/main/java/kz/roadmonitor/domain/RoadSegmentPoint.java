package kz.roadmonitor.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Точка полилинии участка дороги — заменяет PostGIS LINESTRING обычной реляционной таблицей. */
@Entity
@Table(name = "road_segment_points")
@Getter
@Setter
@NoArgsConstructor
public class RoadSegmentPoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "segment_id", nullable = false)
    private RoadSegment segment;

    @Column(nullable = false)
    private double lat;

    @Column(nullable = false)
    private double lon;
}
