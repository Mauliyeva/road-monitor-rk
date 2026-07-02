package kz.roadmonitor.workflow;

import kz.roadmonitor.domain.Contract;
import kz.roadmonitor.domain.RoadSegment;
import kz.roadmonitor.domain.WarrantyTicket;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Рендерит текст досудебной претензии в HTML (вместо PDF-пайплайна — проще для пилота). */
final class ClaimDocumentRenderer {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneOffset.UTC);

    private ClaimDocumentRenderer() {
    }

    static String render(WarrantyTicket ticket, BigDecimal penalty, long daysOverdue, String claimNumber) {
        Contract c = ticket.getContract();
        RoadSegment s = ticket.getSegment();

        return """
                <!DOCTYPE html>
                <html><head><meta charset="utf-8"><style>
                  body { font-family: 'Times New Roman', serif; font-size: 12pt; margin: 2cm; }
                  h1 { text-align: center; font-size: 14pt; }
                </style></head><body>
                <p style="text-align:right;">
                  <b>Кому:</b> %s<br>БИН: %s<br><br>
                  <b>От:</b> %s<br>БИН: %s<br>
                  Исх. № %s от %s
                </p>
                <h1>ДОСУДЕБНАЯ ПРЕТЕНЗИЯ<br>о ненадлежащем исполнении гарантийных обязательств</h1>
                <p>Между %s (далее — Заказчик) и %s (далее — Подрядчик) был заключён договор № %s
                на выполнение работ по укладке асфальтобетонного покрытия на участке «%s».</p>
                <p>Гарантия качества действует до %s.</p>
                <p>Заявка № %d об устранении дефекта дорожного покрытия направлена %s. Срок устранения,
                предусмотренный договором — до %s.</p>
                <p><b>На дату составления настоящей претензии дефект Подрядчиком не устранён (просрочка %d дн.).</b></p>
                <p>На основании статей 350 и 360 Гражданского кодекса Республики Казахстан, требуем:</p>
                <ol>
                  <li>В течение 10 календарных дней устранить выявленный дефект.</li>
                  <li>Уплатить пеню в размере <b>%s тенге</b> (0,1%% от стоимости договора × %d дн. просрочки).</li>
                </ol>
                <p>В случае неудовлетворения требований в указанный срок Заказчик оставляет за собой право
                обратиться в суд.</p>
                <p style="margin-top:24px;">Главный юрисконсульт _______________</p>
                </body></html>
                """.formatted(
                c.getSupplierName(), c.getSupplierBin(),
                c.getCustomerName(), c.getCustomerBin(),
                claimNumber, DATE_FMT.format(java.time.Instant.now()),
                c.getCustomerName(), c.getSupplierName(), c.getContractNumber(),
                s != null ? s.getStreetName() : "—",
                c.getWarrantyUntil(),
                ticket.getId(), DATE_FMT.format(ticket.getCreatedAt()),
                DATE_FMT.format(ticket.getDeadline()),
                daysOverdue,
                formatMoney(penalty), daysOverdue
        );
    }

    private static String formatMoney(BigDecimal amount) {
        return String.format("%,.0f", amount).replace(",", " ");
    }
}
