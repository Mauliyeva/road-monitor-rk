package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.RoadSegmentPoint;

public record SegmentPointDto(double lat, double lon) {
    public static SegmentPointDto from(RoadSegmentPoint p) {
        return new SegmentPointDto(p.getLat(), p.getLon());
    }
}
