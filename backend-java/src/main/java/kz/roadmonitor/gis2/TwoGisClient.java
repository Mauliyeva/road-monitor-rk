package kz.roadmonitor.gis2;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Клиент 2GIS Catalog API (https://catalog.api.2gis.com/3.0/items).
 *
 * У 2GIS нет публичного API для отметок "ямы на дорогах" — эти данные видны только
 * пользователям в приложении и не документированы для внешних разработчиков (см. README).
 * Ключ, выданный на этот проект, — ключ Catalog API (поиск организаций/адресов), реально
 * подтверждён живым запросом при разработке. Здесь он используется по назначению:
 * геокодирование названий улиц из договоров goszakup в координаты для построения точек
 * участков дороги на карте.
 */
@Slf4j
@Component
public class TwoGisClient {

    private static final String BASE_URL = "https://catalog.api.2gis.com/3.0/items";
    /** Астана: центр + разумный радиус поиска, чтобы не залетать в другие города при геокодинге. */
    private static final String ASTANA_POINT = "71.430,51.135";
    private static final int ASTANA_RADIUS_M = 25_000;

    private final RestClient restClient;
    private final String apiKey;

    public TwoGisClient(RestClient.Builder restClientBuilder,
                         @Value("${roadmonitor.gis2.api-key:}") String apiKey) {
        this.restClient = restClientBuilder.baseUrl(BASE_URL).build();
        this.apiKey = apiKey;
    }

    /** Геокодирует название улицы/адреса в Астане. Возвращает null, если не найдено или ключ не задан. */
    public GeoPoint geocodeStreet(String query) {
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("GIS2_API_KEY не задан — геокодирование пропущено для '{}'", query);
            return null;
        }
        if (query == null || query.isBlank()) return null;

        try {
            String url = UriComponentsBuilder.fromPath("")
                    .queryParam("q", query)
                    .queryParam("point", ASTANA_POINT)
                    .queryParam("radius", ASTANA_RADIUS_M)
                    .queryParam("fields", "items.point")
                    .queryParam("key", apiKey)
                    .build()
                    .toUriString();

            JsonNode root = restClient.get().uri(url).retrieve().body(JsonNode.class);
            if (root == null) return null;

            JsonNode items = root.path("result").path("items");
            if (!items.isArray() || items.isEmpty()) return null;

            JsonNode best = null;
            for (JsonNode item : items) {
                if ("street".equals(item.path("type").asText())) {
                    best = item;
                    break;
                }
            }
            if (best == null) best = items.get(0);

            JsonNode point = best.path("point");
            if (point.isMissingNode() || !point.hasNonNull("lat")) return null;

            return new GeoPoint(point.get("lat").asDouble(), point.get("lon").asDouble());
        } catch (Exception e) {
            log.warn("2GIS геокодирование не удалось для '{}': {}", query, e.getMessage());
            return null;
        }
    }
}
