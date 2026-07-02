package kz.roadmonitor.web;

import kz.roadmonitor.domain.Contract;
import kz.roadmonitor.domain.Pothole;
import kz.roadmonitor.repository.ContractRepository;
import kz.roadmonitor.repository.PotholeRepository;
import kz.roadmonitor.web.dto.ContractDto;
import kz.roadmonitor.web.dto.PotholeDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Данные для карты: договоры с участками, отметки дефектов. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MapController {

    private final ContractRepository contractRepository;
    private final PotholeRepository potholeRepository;

    @GetMapping("/contracts")
    public List<ContractDto> contracts() {
        return contractRepository.findAll().stream().map(ContractDto::from).toList();
    }

    @GetMapping("/potholes")
    public List<PotholeDto> potholes() {
        return potholeRepository.findAll().stream().map(PotholeDto::from).toList();
    }

    @GetMapping("/stats")
    public MapStatsDto stats() {
        List<Contract> contracts = contractRepository.findAll();
        List<Pothole> potholes = potholeRepository.findAll();
        long activeWarranties = contracts.stream().filter(Contract::isUnderWarranty).count();
        java.math.BigDecimal totalSum = contracts.stream()
                .map(Contract::getTotalSum)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        return new MapStatsDto(contracts.size(), totalSum, activeWarranties, potholes.size());
    }

    public record MapStatsDto(int contracts, java.math.BigDecimal totalSum, long activeWarranties, int potholes) {
    }
}
