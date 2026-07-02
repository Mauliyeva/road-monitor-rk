package kz.roadmonitor.web.dto;

import kz.roadmonitor.domain.Contract;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ContractDto(
        Long id,
        String gzContractId,
        String contractNumber,
        LocalDate signDate,
        LocalDate endDate,
        int warrantyMonths,
        LocalDate warrantyUntil,
        boolean underWarranty,
        String customerBin,
        String customerName,
        String supplierBin,
        String supplierName,
        BigDecimal totalSum,
        String status,
        String description,
        String sourceUrl,
        List<SegmentDto> segments
) {
    public static ContractDto from(Contract c) {
        return new ContractDto(
                c.getId(), c.getGzContractId(), c.getContractNumber(),
                c.getSignDate(), c.getEndDate(), c.getWarrantyMonths(), c.getWarrantyUntil(), c.isUnderWarranty(),
                c.getCustomerBin(), c.getCustomerName(), c.getSupplierBin(), c.getSupplierName(),
                c.getTotalSum(), c.getStatus().name(), c.getDescription(), c.getSourceUrl(),
                c.getSegments().stream().map(SegmentDto::from).toList()
        );
    }
}
