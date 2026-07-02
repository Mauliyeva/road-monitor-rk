package kz.roadmonitor.repository;

import kz.roadmonitor.domain.RoadSegment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RoadSegmentRepository extends JpaRepository<RoadSegment, Long> {
    List<RoadSegment> findByContractId(Long contractId);
}
