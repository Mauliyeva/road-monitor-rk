package kz.roadmonitor.goszakup;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Извлечение названия улицы из текста описания договора goszakup, например:
 * "Средний ремонт автомобильной дороги по пр. Кабанбай батыра (участок от пр. Туран до пр. Сарыарка)".
 *
 * Это упрощённый regex-подход, а не полноценный NLP-парсер (в оригинальном проектном
 * документе для этого закладывался spaCy + ручная верификация первых 200-300 договоров).
 * Для пилота этого достаточно, чтобы получить точку геокодирования по 2GIS.
 */
public final class StreetNameExtractor {

    private static final Pattern STREET_PATTERN = Pattern.compile(
            "(?:проспект|пр\\.|улица|ул\\.|шоссе|бульвар|мкр\\.?|микрорайон)\\s+[А-ЯЁ][А-Яа-яёЁ\\-. ]{1,40}?" +
                    "(?=[,.()]|\\s+(?:от|до|участок|с\\s|со\\s|в\\s|на\\s)|$)",
            Pattern.UNICODE_CASE
    );

    private StreetNameExtractor() {
    }

    /** Возвращает первое найденное упоминание улицы, либо null. */
    public static String extractFirst(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = STREET_PATTERN.matcher(text);
        if (m.find()) {
            return m.group().trim();
        }
        return null;
    }
}
