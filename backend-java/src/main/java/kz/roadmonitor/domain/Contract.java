package kz.roadmonitor.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Договор на дорожные работы, полученный скраппингом goszakup.gov.kz. */
@Entity
@Table(name = "contracts")
@Getter
@Setter
@NoArgsConstructor
public class Contract {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Регистрационный номер договора на goszakup.gov.kz (уникален, ключ дедупликации при скраппинге). */
    @Column(name = "gz_contract_id", unique = true, nullable = false)
    private String gzContractId;

    @Column(name = "contract_number")
    private String contractNumber;

    @Column(name = "sign_date")
    private LocalDate signDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "warranty_months", nullable = false)
    private int warrantyMonths = 36;

    @Column(name = "customer_bin")
    private String customerBin;

    @Column(name = "customer_name")
    private String customerName;

    @Column(name = "supplier_bin")
    private String supplierBin;

    @Column(name = "supplier_name")
    private String supplierName;

    @Column(name = "total_sum", precision = 18, scale = 2)
    private BigDecimal totalSum = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ContractStatus status = ContractStatus.ACTIVE;

    @Column(name = "resolution_days")
    private int resolutionDays = 10;

    @Column(name = "description")
    private String description;

    @Column(name = "source_url")
    private String sourceUrl;

    @OneToMany(mappedBy = "contract", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RoadSegment> segments = new ArrayList<>();

    /** Дата окончания гарантии = дата сдачи работ (или подписания) + срок гарантии. */
    public LocalDate getWarrantyUntil() {
        LocalDate base = endDate != null ? endDate : signDate;
        return base == null ? null : base.plusMonths(warrantyMonths);
    }

    public boolean isUnderWarranty() {
        LocalDate until = getWarrantyUntil();
        return until != null && !until.isBefore(LocalDate.now());
    }
}
