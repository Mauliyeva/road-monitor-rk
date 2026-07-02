package kz.roadmonitor.goszakup;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDate;

/** Доп. поля, извлекаемые со страницы детали договора (краткое содержание, факт. дата исполнения). */
@Value
@Builder
public class GoszakupContractDetail {
    String descriptionRu;
    LocalDate endDate;
}
