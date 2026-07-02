package kz.roadmonitor.util;

/** Геометрия на сфере (замена PostGIS ST_Distance/ST_DWithin для простой реляционной схемы). */
public final class GeoUtils {

    private static final double EARTH_RADIUS_M = 6_371_000.0;

    private GeoUtils() {
    }

    /** Расстояние между двумя точками по формуле гаверсинуса, в метрах. */
    public static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_M * c;
    }

    /** Минимальное расстояние от точки до отрезка [a-b] в приближении "плоской земли" (для коротких расстояний). */
    public static double distanceToSegmentMeters(double lat, double lon, double aLat, double aLon, double bLat, double bLon) {
        double x = lon, y = lat;
        double x1 = aLon, y1 = aLat, x2 = bLon, y2 = bLat;
        double A = x - x1, B = y - y1, C = x2 - x1, D = y2 - y1;
        double dot = A * C + B * D;
        double lenSq = C * C + D * D;
        double t = lenSq == 0 ? -1 : dot / lenSq;
        t = Math.max(0, Math.min(1, t));
        double projX = x1 + t * C, projY = y1 + t * D;
        return distanceMeters(lat, lon, projY, projX);
    }
}
