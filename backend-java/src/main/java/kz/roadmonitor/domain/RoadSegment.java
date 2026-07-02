package kz.roadmonitor.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** Участок дороги (полилиния), на котором выполнялись работы по договору. */
@Entity
@Table(name = "road_segments")
@Getter
@Setter
@NoArgsConstructor
public class RoadSegment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_id", nullable = false)
    private Contract contract;

    @Column(name = "street_name", nullable = false)
    private String streetName;

    @Column(name = "from_landmark")
    private String fromLandmark;

    @Column(name = "to_landmark")
    private String toLandmark;

    @Column(name = "length_m")
    private Integer lengthM;

    @OneToMany(mappedBy = "segment", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderColumn(name = "sequence")
    private List<RoadSegmentPoint> points = new ArrayList<>();

    public void addPoint(double lat, double lon) {
        RoadSegmentPoint p = new RoadSegmentPoint();
        p.setSegment(this);
        p.setLat(lat);
        p.setLon(lon);
        points.add(p);
    }
}
