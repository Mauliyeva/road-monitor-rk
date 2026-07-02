package kz.roadmonitor.repository;

import kz.roadmonitor.domain.Pothole;
import kz.roadmonitor.domain.PotholeSource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PotholeRepository extends JpaRepository<Pothole, Long> {
    Optional<Pothole> findBySourceAndExternalId(PotholeSource source, String externalId);
}
