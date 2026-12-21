package com.maraberto.beaches.application;

import com.maraberto.beaches.api.BeachDetail;
import com.maraberto.beaches.api.BeachMap;
import com.maraberto.beaches.api.BathingAreaMapChanged;
import com.maraberto.beaches.api.BeachChanged;
import com.maraberto.beaches.api.NearbyBeaches;
import com.maraberto.beaches.api.PublicSearchHit;
import com.maraberto.beaches.infra.PublicBeachRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Consulta pública de praias e setores com cache curto em memória.
 *
 * <p>A lista depende da posição de quem consulta, então o cache é por célula de
 * aproximadamente 110 m (3 casas decimais) e raio — <strong>nunca</strong> é
 * gravado, logado ou compartilhado entre instâncias. A posição continua sendo
 * dado efêmero de request (ADR-012); o que fica retido é só o resultado
 * público do mapa, invalidado a cada importação.
 *
 * <p>O teto de 30 km é regra de produto, não só de performance: a lista mostra
 * o que dá para alcançar, não o estado inteiro.
 */
@Service
public class BeachMapQueryService {

    /** Raio máximo da consulta pública, em metros. */
    public static final int MAX_RADIUS_METERS = 30_000;
    public static final int DEFAULT_RADIUS_METERS = MAX_RADIUS_METERS;

    /**
     * Tolerância da simplificação da geometria, em graus (≈ 5 m). O suficiente
     * para o zoom de bairro sem mudar o desenho do setor; a geometria completa
     * continua no banco.
     */
    public static final double SIMPLIFY_TOLERANCE = 5e-5;

    private static final Duration CACHE_TTL = Duration.ofSeconds(120);
    private static final int CACHE_MAX_ENTRIES = 512;

    private final PublicBeachRepository repository;
    private final SearchPort searchPort;
    private final ReentrantLock cacheLock = new ReentrantLock();
    /** LRU nativo limitado para evitar cache stampede (zero dependência externa). */
    private final Map<String, CacheEntry> cache = new LinkedHashMap<>(CACHE_MAX_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
            return size() > CACHE_MAX_ENTRIES;
        }
    };

    public BeachMapQueryService(PublicBeachRepository repository, SearchPort searchPort) {
        this.repository = repository;
        this.searchPort = searchPort;
    }

    public java.util.List<PublicSearchHit> search(String query, Double latitude, Double longitude, int limit) {
        if ((latitude == null) != (longitude == null)) {
            throw new InvalidLocationException("Informe latitude e longitude juntas para ordenar por distância");
        }
        if (latitude != null) {
            requireLatitude(latitude);
            requireLongitude(longitude);
        }
        return searchPort.searchPublic(query, latitude, longitude, limit);
    }

    public NearbyBeaches nearby(Double latitude, Double longitude, Integer radiusMeters) {
        double lat = requireLatitude(latitude);
        double lon = requireLongitude(longitude);
        int radius = requireRadius(radiusMeters);

        String key = nearbyKey(lat, lon, radius);
        return cached(key, () -> new NearbyBeaches(
                radius,
                repository.findPositionAt(lat, lon).orElse(null),
                repository.findNearby(lat, lon, radius)));
    }

    public BeachDetail detail(UUID beachId) {
        if (beachId == null) {
            throw new InvalidLocationException("Identificador da área de banho é obrigatório");
        }
        return cached("detail:" + beachId,
                () -> repository.findDetail(beachId)
                        .orElseThrow(() -> new BeachNotFoundException(beachId)));
    }

    /**
     * Geometria da área e dos setores, pronta para o mapa.
     *
     * <p>Nunca devolve a geometria completa: o cliente desenha no zoom de
     * bairro, e o {@code ETag} evita baixar o mesmo polígono de novo.
     */
    public BeachMap map(UUID beachId) {
        if (beachId == null) {
            throw new InvalidLocationException("Identificador da área de banho é obrigatório");
        }
        return cached("map:" + beachId,
                () -> repository.findMap(beachId, SIMPLIFY_TOLERANCE)
                        .orElseThrow(() -> new BeachNotFoundException(beachId)));
    }

    /**
     * Identificador de versão da geometria daquela área ({@code ETag}).
     *
     * <p>Inclui a área porque a versão do mapa é global: sem o identificador,
     * um {@code If-None-Match} de outra praia responderia {@code 304} para uma
     * área que o cliente nunca viu. A versão muda só quando um lote é aplicado,
     * que é quando a projeção é recarregada.
     */
    public String etag(UUID beachId) {
        if (beachId == null) {
            throw new InvalidLocationException("Identificador da área de banho é obrigatório");
        }
        return String.format(Locale.ROOT, "\"%s-%s-t%s\"",
                beachId, repository.mapVersion(), SIMPLIFY_TOLERANCE);
    }

    /** O mapa mudou: o resultado público em cache deixou de valer. */
    @EventListener({BathingAreaMapChanged.class, BeachChanged.class})
    public void invalidate() {
        cacheLock.lock();
        try {
            cache.clear();
        } finally {
            cacheLock.unlock();
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, java.util.function.Supplier<T> loader) {
        Instant now = Instant.now();
        CacheEntry entry;
        cacheLock.lock();
        try {
            entry = cache.get(key);
        } finally {
            cacheLock.unlock();
        }
        if (entry != null && entry.expiresAt().isAfter(now)) {
            return (T) entry.value();
        }
        // Carregamento fora do lock para não bloquear Virtual Threads em I/O.
        T value = loader.get();
        cacheLock.lock();
        try {
            cache.put(key, new CacheEntry(value, now.plus(CACHE_TTL)));
        } finally {
            cacheLock.unlock();
        }
        return value;
    }

    private static String nearbyKey(double lat, double lon, int radius) {
        // Arredondar a chave é o que evita guardar a posição exata: a célula de
        // 0,001° (~110 m) é pública o suficiente para agrupar consultas
        // próximas e grosseira demais para reconstruir um trajeto.
        return String.format(Locale.ROOT, "nearby:%.3f,%.3f,%d", lat, lon, radius);
    }

    private static double requireLatitude(Double latitude) {
        if (latitude == null) {
            throw new InvalidLocationException(
                    "Informe a latitude e a longitude para listar as praias num raio de até 30 km");
        }
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90) {
            throw new InvalidLocationException("Latitude fora do intervalo permitido (-90 a 90)");
        }
        return latitude;
    }

    private static double requireLongitude(Double longitude) {
        if (longitude == null) {
            throw new InvalidLocationException(
                    "Informe a latitude e a longitude para listar as praias num raio de até 30 km");
        }
        if (!Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            throw new InvalidLocationException("Longitude fora do intervalo permitido (-180 a 180)");
        }
        return longitude;
    }

    private static int requireRadius(Integer radiusMeters) {
        if (radiusMeters == null) {
            return DEFAULT_RADIUS_METERS;
        }
        if (radiusMeters <= 0 || radiusMeters > MAX_RADIUS_METERS) {
            throw new InvalidLocationException(
                    "O raio deve estar entre 1 e " + MAX_RADIUS_METERS + " metros");
        }
        return radiusMeters;
    }

    private record CacheEntry(Object value, Instant expiresAt) {
    }
}
