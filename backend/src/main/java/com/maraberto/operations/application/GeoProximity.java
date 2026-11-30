package com.maraberto.operations.application;

import java.util.List;
import java.util.function.ToDoubleFunction;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Filtro espacial leve por proximidade (até 30 km) para consultas do mapa público.
 *
 * <p>Permite que o cliente receba apenas estruturas, bandeiras e alertas próximos
 * da posição do usuário, evitando trafegar o estado inteiro em UFs extensas.
 */
public final class GeoProximity {

    public static final int DEFAULT_RADIUS_METERS = 30_000;
    public static final int MAX_RADIUS_METERS = 30_000;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private GeoProximity() {}

    public static <T> List<T> filter(
            List<T> items,
            Double lat,
            Double lon,
            Integer radiusM,
            ToDoubleFunction<T> latExtractor,
            ToDoubleFunction<T> lonExtractor) {
        if (lat == null && lon == null) {
            return items;
        }
        if (lat == null || lon == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Informe latitude e longitude juntas ou nenhuma.");
        }
        if (!Double.isFinite(lat) || !Double.isFinite(lon)
                || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Coordenadas fora dos limites WGS 84.");
        }
        int effectiveRadius = radiusM == null ? DEFAULT_RADIUS_METERS : radiusM;
        if (effectiveRadius <= 0 || effectiveRadius > MAX_RADIUS_METERS) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "O raio deve estar entre 1 e " + MAX_RADIUS_METERS + " metros.");
        }

        return items.stream()
                .filter(item -> distanceMeters(
                        lat,
                        lon,
                        latExtractor.applyAsDouble(item),
                        lonExtractor.applyAsDouble(item)) <= effectiveRadius)
                .toList();
    }

    public static double distanceMeters(
            double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double radLat1 = Math.toRadians(lat1);
        double radLat2 = Math.toRadians(lat2);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(radLat1) * Math.cos(radLat2)
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
