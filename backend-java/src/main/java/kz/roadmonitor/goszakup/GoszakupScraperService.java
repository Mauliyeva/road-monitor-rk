package kz.roadmonitor.goszakup;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Скраппинг публичного реестра договоров goszakup.gov.kz (без GraphQL-токена).
 *
 * Реестр: https://goszakup.gov.kz/ru/registry/contract — обычная серверная HTML-таблица
 * (id="search-result"), фильтруется GET-параметрами filter[...]. Структура подтверждена
 * вручную на реальном сайте на момент написания; при изменении вёрстки сайта потребуется
 * скорректировать селекторы и индексы колонок ниже.
 *
 * ВАЖНО: у формы поиска есть параметр filter[kato], но соответствующий <select> заполняется
 * через select2/AJAX и его внутренние коды не восстанавливаются из статичной страницы —
 * поэтому фильтрация "только Астана" здесь делается по вхождению "Астана" в наименование
 * заказчика (колонка "Заказчик"), а не по системному коду КАТО. Это practical-компромисс,
 * не 100% строгий, но рабочий для пилота.
 */
@Slf4j
@Service
public class GoszakupScraperService {

    private static final String REGISTRY_URL = "https://goszakup.gov.kz/ru/registry/contract";

    /** Ключевые слова для отбора дорожных работ по укладке асфальта (перебираем по одному —
     *  форма поиска goszakup ищет по одной фразе за раз). */
    private static final List<String> ASPHALT_KEYWORDS = List.of(
            "асфальт",
            "дорожного покрытия",
            "ремонт дорог",
            "капитальный ремонт улиц"
    );

    /** Коды статусов реестра goszakup: 190 = Действует, 390 = Исполнен. */
    private static final List<String> ACTIVE_STATUS_CODES = List.of("190", "390");

    private static final String CITY_MARKER = "Астана";
    private static final int MAX_PAGES_PER_KEYWORD = 15;

    private final String userAgent;

    public GoszakupScraperService(
            @Value("${roadmonitor.scraper.user-agent:Mozilla/5.0 (compatible; RoadMonitorRK/1.0)}") String userAgent) {
        this.userAgent = userAgent;
    }

    /** Собирает договоры на асфальтовые/дорожные работы в Астане за последние {@code months} месяцев. */
    public List<ScrapedContract> scrapeAstanaAsphaltContracts(int months) {
        LocalDate since = LocalDate.now().minusMonths(months);
        Map<String, ScrapedContract> byId = new LinkedHashMap<>();

        for (String keyword : ASPHALT_KEYWORDS) {
            try {
                scrapeKeyword(keyword, since, byId);
            } catch (IOException e) {
                log.warn("Не удалось скачать реестр goszakup по ключевому слову '{}': {}", keyword, e.getMessage());
            }
        }
        log.info("goszakup: собрано {} уникальных договоров по Астане за {} мес.", byId.size(), months);
        return List.copyOf(byId.values());
    }

    private void scrapeKeyword(String keyword, LocalDate since, Map<String, ScrapedContract> out) throws IOException {
        for (int page = 1; page <= MAX_PAGES_PER_KEYWORD; page++) {
            String url = UriComponentsBuilder.fromHttpUrl(REGISTRY_URL)
                    .queryParam("filter[buy_name]", keyword)
                    .queryParam("filter[status][]", ACTIVE_STATUS_CODES.toArray())
                    .queryParam("page", page)
                    .build()
                    .toUriString();

            Document doc = Jsoup.connect(url)
                    .userAgent(userAgent)
                    .timeout(20_000)
                    .get();

            Elements rows = doc.select("table#search-result tbody tr");
            if (rows.isEmpty()) {
                break; // страниц больше нет
            }

            int addedThisPage = 0;
            for (Element row : rows) {
                ScrapedContract c = parseRow(row);
                if (c == null) continue;
                if (out.containsKey(c.getGzContractId())) continue;
                if (!"Основной договор".equals(c.getContractType())) continue;
                if (c.getCustomerName() == null
                        || !c.getCustomerName().toLowerCase(new Locale("ru")).contains(CITY_MARKER.toLowerCase(new Locale("ru")))) {
                    continue;
                }
                if (c.getSignDate() != null && c.getSignDate().isBefore(since)) continue;

                out.put(c.getGzContractId(), c);
                addedThisPage++;
            }
            if (addedThisPage == 0 && rows.size() < 20) {
                // страница была последней содержательной (короткая, без нового совпадения) — не листаем дальше
                break;
            }
        }
    }

    private ScrapedContract parseRow(Element row) {
        Elements tds = row.select("> td");
        if (tds.size() < 9) return null;

        String id = tds.get(0).text().trim();
        if (id.isEmpty()) return null;

        Element numberLink = tds.get(1).selectFirst("a");
        String contractNumber = numberLink != null ? numberLink.text().trim() : tds.get(1).text().trim();
        String sourceUrl = numberLink != null ? numberLink.attr("href") : null;

        String contractType = tds.get(3).text().trim();
        String statusText = tds.get(4).text().trim();
        LocalDate signDate = parseDate(tds.get(5).text().trim());
        BigDecimal sum = parseAmount(tds.get(6).text().trim());
        String customerName = tds.get(7).text().trim();
        String supplierName = tds.get(8).text().trim();
        String method = tds.size() > 9 ? tds.get(9).text().trim() : null;

        return ScrapedContract.builder()
                .gzContractId(id)
                .contractNumber(contractNumber)
                .contractType(contractType)
                .statusText(statusText)
                .signDate(signDate)
                .totalSum(sum)
                .customerName(customerName)
                .supplierName(supplierName)
                .method(method)
                .sourceUrl(sourceUrl)
                .build();
    }

    /**
     * Догружает страницу деталей договора и извлекает краткое содержание (описание предмета
     * закупки на русском) и фактическую дату исполнения — на странице списка их нет.
     */
    public GoszakupContractDetail fetchDetail(String sourceUrl) {
        if (sourceUrl == null || sourceUrl.isBlank()) return null;
        try {
            Document doc = Jsoup.connect(sourceUrl).userAgent(userAgent).timeout(20_000).get();
            String description = findLotFieldValue(doc, "Краткое содержание договора на русском языке");
            String factDate = findLotFieldValue(doc, "Фактическая дата исполнения");
            String planDate = findLotFieldValue(doc, "Срок действия договора");
            LocalDate endDate = parseDate(!isBlankOrDash(factDate) ? factDate : planDate);
            return GoszakupContractDetail.builder()
                    .descriptionRu(description)
                    .endDate(endDate)
                    .build();
        } catch (IOException e) {
            log.warn("Не удалось загрузить детали договора {}: {}", sourceUrl, e.getMessage());
            return null;
        }
    }

    private static boolean isBlankOrDash(String s) {
        return s == null || s.isBlank() || s.trim().equals("-------");
    }

    private static String findLotFieldValue(Document doc, String label) {
        for (Element row : doc.select("table.table-lot tr")) {
            Elements tds = row.select("> td");
            if (tds.size() >= 2 && tds.get(0).text().trim().equalsIgnoreCase(label)) {
                return tds.get(1).text().trim();
            }
        }
        return null;
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDateTime.parse(raw, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toLocalDate();
        } catch (Exception e) {
            try {
                return LocalDate.parse(raw.substring(0, 10));
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private static BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) return BigDecimal.ZERO;
        String cleaned = raw.replace(" ", "").replace(" ", "").replace(",", ".");
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
