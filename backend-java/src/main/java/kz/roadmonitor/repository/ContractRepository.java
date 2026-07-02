package kz.roadmonitor.repository;

import kz.roadmonitor.domain.Contract;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ContractRepository extends JpaRepository<Contract, Long> {
    Optional<Contract> findByGzContractId(String gzContractId);
}
