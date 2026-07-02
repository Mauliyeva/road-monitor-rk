package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.RoadSegment;

import java.util.List;

public record SegmentDto(
        Long id,
        Long contractId,
        String streetName,
        String fromLandmark,
        String toLandmark,
        Integer lengthM,
        List<SegmentPointDto> points
) {
    public static SegmentDto from(RoadSegment s) {
        return new SegmentDto(
                s.getId(),
                s.getContract() != null ? s.getContract().getId() : null,
                s.getStreetName(),
                s.getFromLandmark(),
                s.getToLandmark(),
                s.getLengthM(),
                s.getPoints().stream().map(SegmentPointDto::from).toList()
        );
    }
}
