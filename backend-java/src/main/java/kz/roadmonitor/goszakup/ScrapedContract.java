package kz.roadmonitor.goszakup;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Результат разбора одной строки реестра договоров goszakup.gov.kz. */
@Value
@Builder
public class ScrapedContract {
    String gzContractId;
    String contractNumber;
    String contractType;
    String statusText;
    LocalDate signDate;
    BigDecimal totalSum;
    String customerName;
    String supplierName;
    String method;
    String sourceUrl;
}
