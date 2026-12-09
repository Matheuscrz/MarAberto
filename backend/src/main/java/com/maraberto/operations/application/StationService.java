package com.maraberto.operations.application;

import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEntityTypes;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.media.api.MediaCatalog;
import com.maraberto.operations.api.CreateStationRequest;
import com.maraberto.operations.api.PostChanged;
import com.maraberto.operations.api.PublicStation;
import com.maraberto.operations.api.StationAdminView;
import com.maraberto.operations.api.StationCursor;
import com.maraberto.operations.api.StationPage;
import com.maraberto.operations.api.StationPositionRequest;
import com.maraberto.operations.domain.StationKind;
import com.maraberto.operations.domain.StationNotFoundException;
import com.maraberto.operations.domain.StationOutsideShiftException;
import com.maraberto.operations.domain.StationPositionSource;
import com.maraberto.operations.infra.PublicOperationsRepository;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Estruturas operacionais: leitura pública, cadastro em campo e
 * ativação/reposição no painel.
 *
 * <p>Desativar não apaga nada: plantões e ocorrências continuam apontando para
 * a mesma linha. O que muda é a elegibilidade — posto inativo some do mapa
 * público e da lista de destinos do plantão. A posição pode ser cadastrada e
 * reposta com o GPS do aparelho (RF11); a origem fica registrada.
 *
 * <p>Quem está em campo também desativa a própria estrutura: se o posto fechou
 * ou a base móvel vai sair da praia, o pin sai do mapa na hora, sem esperar a
 * TI. A coordenação e a TI podem alternar qualquer estrutura.
 */
@Service
public class StationService {

    /** Teto de fotos por estrutura, o mesmo da sinalização. */
    private static final int MAX_PHOTOS = 3;

    /** Página padrão/teto da lista de estruturas e tamanho do termo de busca. */
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_QUERY_LENGTH = 120;

    private final PublicOperationsRepository publicRepository;
    private final MediaCatalog mediaCatalog;
    private final NamedParameterJdbcTemplate jdbc;
    private final AuditTrail auditTrail;
    private final ApplicationEventPublisher events;
    private final Duration mobileBaseIdleTimeout;

    public StationService(
            PublicOperationsRepository publicRepository,
            MediaCatalog mediaCatalog,
            NamedParameterJdbcTemplate jdbc,
            AuditTrail auditTrail,
            ApplicationEventPublisher events,
            @Value("${maraberto.operations.mobile-bases.idle-timeout:PT24H}")
                    Duration mobileBaseIdleTimeout) {
        this.publicRepository = publicRepository;
        this.mediaCatalog = mediaCatalog;
        this.jdbc = jdbc;
        this.auditTrail = auditTrail;
        this.events = events;
        this.mobileBaseIdleTimeout = mobileBaseIdleTimeout;
    }

    @Transactional(readOnly = true)
    public List<PublicStation> publicStations() {
        return publicRepository.findStations();
    }

    /** Estrutura única na visão do operador (inclusive desativada). */
    @Transactional(readOnly = true)
    public StationAdminView station(StationKind kind, UUID id) {
        return station(null, true, kind, id);
    }

    @Transactional(readOnly = true)
    public StationAdminView station(UUID requesterId, boolean unrestricted, StationKind kind, UUID id) {
        StationAdminView found = findAdmin(kind, id).orElseThrow(StationNotFoundException::new);
        if (!unrestricted && found.beachId() != null && !isBeachInScope(requesterId, found.beachId())) {
            throw new StationNotFoundException();
        }
        return found;
    }

    /**
     * Lista paginada do painel da TI, com filtros de estado, tipo e nome.
     *
     * <p>A página é do servidor: o cliente escolhe "só ativos" (o padrão da
     * coordenação), um tipo e um termo de busca, e avança pelo cursor estável
     * de {@code (kind, name, id)}. O total considera o filtro, não a página,
     * para a tela mostrar quantos registros existem sem carregar tudo.
     */
    @Transactional(readOnly = true)
    public StationPage adminStations(
            Boolean active, StationKind kind, String query, int limit, String cursor) {
        return listStations(null, true, active, kind, query, limit, cursor);
    }

    /**
     * Estruturas no console de campo, ativas ou não.
     *
     * <p>É a mesma visão da lista pública, com o histórico inativo que a
     * coordenação mantém: o operador precisa saber onde o posto/base foi
     * cadastrado e por que ele saiu do mapa. A base móvel ativa aparece com ou
     * sem plantão aberto. Ler não altera permissão: a ativação em campo
     * continua restrita à estrutura do próprio plantão (ADR-024).
     */
    @Transactional(readOnly = true)
    public StationPage fieldStations(
            Boolean active, StationKind kind, String query, int limit, String cursor) {
        return fieldStations(null, true, active, kind, query, limit, cursor);
    }

    @Transactional(readOnly = true)
    public StationPage fieldStations(
            UUID requesterId,
            boolean unrestricted,
            Boolean active,
            StationKind kind,
            String query,
            int limit,
            String cursor) {
        return listStations(requesterId, unrestricted, active, kind, query, limit, cursor);
    }

    private StationPage listStations(
            UUID requesterId,
            boolean unrestricted,
            Boolean active,
            StationKind kind,
            String query,
            int limit,
            String cursor) {
        int size = clampLimit(limit);
        String term = normalizedQuery(query);
        StationCursor after = StationCursor.decode(cursor);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("active", active, Types.BOOLEAN)
                .addValue("kind", kind == null ? null : kind.name(), Types.VARCHAR)
                .addValue("q", term == null ? null : "%" + term + "%", Types.VARCHAR)
                .addValue("requesterId", requesterId, Types.OTHER)
                .addValue("unrestricted", unrestricted, Types.BOOLEAN)
                .addValue("limit", size + 1);
        StringBuilder sql = new StringBuilder("""
                        SELECT id,
                               kind,
                               name,
                               beach_id,
                               beach_name,
                               ST_Y(location::geometry) AS latitude,
                               ST_X(location::geometry) AS longitude,
                               position_source,
                               position_accuracy_m,
                               position_updated_at,
                               active,
                               deactivated_at,
                               status_note,
                               photo_urls
                          FROM station_catalog
                         WHERE (:active IS NULL OR active = :active)
                           AND (:kind IS NULL OR kind = :kind)
                           AND (:q IS NULL OR name ILIKE :q)
                           AND (
                               :unrestricted = TRUE
                               OR beach_id IS NULL
                               OR NOT EXISTS (
                                   SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                               OR beach_id IN (
                                   SELECT ubs.beach_id FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                           )
                        """);
        if (after != null) {
            // Keyset explícito (e não comparação de linha) para o driver
            // inferir o tipo de cada parâmetro sem depender de cast implícito.
            sql.append("""
                             AND (kind > :afterKind
                                  OR (kind = :afterKind AND name > :afterName)
                                  OR (kind = :afterKind AND name = :afterName AND id > :afterId))
                            """);
            params.addValue("afterKind", after.kind().name());
            params.addValue("afterName", after.name());
            params.addValue("afterId", after.id(), Types.OTHER);
        }
        sql.append(" ORDER BY kind, name, id LIMIT :limit");

        List<StationAdminView> rows = jdbc.query(
                sql.toString(), params, (rs, rowNum) -> adminView(rs));
        boolean hasMore = rows.size() > size;
        List<StationAdminView> items = hasMore
                ? List.copyOf(rows.subList(0, size))
                : List.copyOf(rows);
        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            StationAdminView last = items.getLast();
            nextCursor = new StationCursor(last.kind(), last.name(), last.id()).encode();
        }
        return new StationPage(
                items, nextCursor, hasMore, countStations(requesterId, unrestricted, active, kind, term));
    }

    private long countStations(
            UUID requesterId, boolean unrestricted, Boolean active, StationKind kind, String term) {
        Long total = jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM station_catalog
                         WHERE (:active IS NULL OR active = :active)
                           AND (:kind IS NULL OR kind = :kind)
                           AND (:q IS NULL OR name ILIKE :q)
                           AND (
                               :unrestricted = TRUE
                               OR beach_id IS NULL
                               OR NOT EXISTS (
                                   SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                               OR beach_id IN (
                                   SELECT ubs.beach_id FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                           )
                        """,
                new MapSqlParameterSource()
                        .addValue("active", active, Types.BOOLEAN)
                        .addValue("kind", kind == null ? null : kind.name(), Types.VARCHAR)
                        .addValue("q", term == null ? null : "%" + term + "%", Types.VARCHAR)
                        .addValue("requesterId", requesterId, Types.OTHER)
                        .addValue("unrestricted", unrestricted, Types.BOOLEAN),
                Long.class);
        return total == null ? 0 : total;
    }

    private static int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(limit, MAX_PAGE_SIZE);
    }

    private static String normalizedQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_QUERY_LENGTH
                ? trimmed.substring(0, MAX_QUERY_LENGTH)
                : trimmed;
    }

    /**
     * Cadastra a estrutura na posição atual do aparelho (RF11).
     *
     * <p>Posto fixo exige a área de banho: ele pertence ao mapeamento e é o
     * destino do plantão. Base móvel não tem praia — ela aparece no mapa
     * enquanto houver plantão vivo nela. As fotos já foram enviadas pelo mesmo
     * operador e são anexadas depois do cadastro, na ordem em que chegaram.
     */
    @Transactional
    public StationAdminView createStation(UUID userId, CreateStationRequest request) {
        return createStation(userId, true, true, request);
    }

    @Transactional
    public StationAdminView createStation(
            UUID userId, boolean unrestricted, CreateStationRequest request) {
        return createStation(userId, unrestricted, unrestricted, request);
    }

    @Transactional
    public StationAdminView createStation(
            UUID userId, boolean privileged, boolean isAdmin, CreateStationRequest request) {
        List<UUID> mediaIds = validatedMediaIds(userId, request.mediaIds());
        if (request.kind() == StationKind.FIXED) {
            if (request.beachId() == null) {
                throw new IllegalArgumentException(
                        "Posto fixo precisa pertencer a uma área de banho");
            }
            requireActiveBeach(request.beachId());
            if (!isAdmin) {
                if (!isBeachInScope(userId, request.beachId())) {
                    throw new StationOutsideShiftException();
                }
                // A-09: LIFEGUARD sem plantão vivo na praia-alvo não pode criar posto FIXED.
                if (!privileged && !hasOpenShiftOnBeach(userId, request.beachId())) {
                    throw new StationOutsideShiftException();
                }
            }
            UUID createdId = jdbc.queryForObject("""
                            INSERT INTO lifeguard_posts
                                (beach_id, name, location, active, position_source,
                                 position_accuracy_m, position_updated_at)
                            VALUES (:beachId, :name,
                                    CAST(ST_SetSRID(ST_MakePoint(
                                            CAST(:longitude AS double precision),
                                            CAST(:latitude AS double precision)), 4326)
                                        AS geography),
                                    TRUE, 'DEVICE_GPS',
                                    CAST(:accuracy AS numeric(7, 1)), NOW())
                            RETURNING id
                            """,
                    positionParameters(request.latitude(), request.longitude())
                            .addValue("beachId", request.beachId())
                            .addValue("name", request.name().trim())
                            .addValue("accuracy", request.accuracyMeters()),
                    UUID.class);
            attachMedia(StationKind.FIXED, createdId, mediaIds);
            StationAdminView created = findAdmin(StationKind.FIXED, createdId)
                    .orElseThrow(StationNotFoundException::new);
            events.publishEvent(new PostChanged(
                    createdId, StationKind.FIXED.name(), created.active()));
            return created;
        }

        UUID createdId = jdbc.queryForObject("""
                        INSERT INTO mobile_bases
                            (name, location, active, position_source,
                             position_accuracy_m, position_updated_at)
                        VALUES (:name,
                                CAST(ST_SetSRID(ST_MakePoint(
                                        CAST(:longitude AS double precision),
                                        CAST(:latitude AS double precision)), 4326)
                                    AS geography),
                                TRUE, 'DEVICE_GPS',
                                CAST(:accuracy AS numeric(7, 1)), NOW())
                        RETURNING id
                        """,
                positionParameters(request.latitude(), request.longitude())
                        .addValue("name", request.name().trim())
                        .addValue("accuracy", request.accuracyMeters()),
                UUID.class);
        attachMedia(StationKind.MOBILE, createdId, mediaIds);
        StationAdminView created = findAdmin(StationKind.MOBILE, createdId)
                .orElseThrow(StationNotFoundException::new);
        events.publishEvent(new PostChanged(
                createdId, StationKind.MOBILE.name(), created.active()));
        return created;
    }

    /** Reposiciona a estrutura com a leitura atual do aparelho (RF11). */
    @Transactional
    public StationAdminView moveStation(
            UUID actorId,
            boolean privileged,
            StationKind kind,
            UUID id,
            StationPositionRequest request) {
        return moveStation(actorId, privileged, privileged, kind, id, request);
    }

    @Transactional
    public StationAdminView moveStation(
            UUID actorId,
            boolean privileged,
            boolean isAdmin,
            StationKind kind,
            UUID id,
            StationPositionRequest request) {
        StationAdminView current = findAdmin(kind, id).orElseThrow(StationNotFoundException::new);
        authorizeStationMutation(actorId, privileged, isAdmin, kind, id, current.beachId());
        String table = tableOf(kind);
        int updated = jdbc.update("""
                        UPDATE %s
                           SET location = CAST(ST_SetSRID(ST_MakePoint(
                                   CAST(:longitude AS double precision),
                                   CAST(:latitude AS double precision)), 4326) AS geography),
                               position_source = 'DEVICE_GPS',
                               position_accuracy_m = CAST(:accuracy AS numeric(7, 1)),
                               position_updated_at = NOW(),
                               updated_at = NOW()
                         WHERE id = :id
                        """.formatted(table),
                positionParameters(request.latitude(), request.longitude())
                        .addValue("id", id)
                        .addValue("accuracy", request.accuracyMeters()));
        if (updated == 0) {
            throw new StationNotFoundException();
        }
        auditTrail.record(AuditEvent.of(
                actorId,
                AuditActions.STATION_REPOSITIONED,
                AuditEntityTypes.STATION,
                id,
                Map.of("kind", kind.name())));
        StationAdminView moved = findAdmin(kind, id)
                .orElseThrow(StationNotFoundException::new);
        events.publishEvent(new PostChanged(id, kind.name(), moved.active()));
        return moved;
    }

    /**
     * Alterna a estrutura a partir do console de campo.
     *
     * <p>O guarda-vidas só mexe na estrutura do próprio plantão aberto: é o
     * posto/base onde ele está, e desativar não apaga o turno nem a ocorrência
     * em andamento. A coordenação e a TI podem alternar qualquer estrutura.
     */
    @Transactional
    public StationAdminView setActiveInField(
            UUID userId,
            boolean privileged,
            StationKind kind,
            UUID id,
            boolean active,
            String statusNote) {
        return setActiveInField(userId, privileged, privileged, kind, id, active, statusNote);
    }

    @Transactional
    public StationAdminView setActiveInField(
            UUID userId,
            boolean privileged,
            boolean isAdmin,
            StationKind kind,
            UUID id,
            boolean active,
            String statusNote) {
        StationAdminView current = findAdmin(kind, id).orElseThrow(StationNotFoundException::new);
        authorizeStationMutation(userId, privileged, isAdmin, kind, id, current.beachId());
        return setActive(userId, kind, id, active, statusNote);
    }

    private void authorizeStationMutation(
            UUID actorId,
            boolean privileged,
            boolean isAdmin,
            StationKind kind,
            UUID stationId,
            UUID beachId) {
        if (isAdmin) {
            return;
        }
        if (privileged) {
            if (beachId != null && !isBeachInScope(actorId, beachId)) {
                throw new StationOutsideShiftException();
            }
            return;
        }
        if (!ownedByOpenShift(actorId, kind, stationId)) {
            throw new StationOutsideShiftException();
        }
    }

    private boolean hasOpenShiftOnBeach(UUID userId, UUID targetBeachId) {
        Boolean onBeach = jdbc.query("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM shift_sessions s
                              LEFT JOIN lifeguard_posts p ON p.id = s.post_id
                             WHERE s.user_id = :userId
                               AND s.ended_at IS NULL
                               AND (
                                   p.beach_id = :beachId
                                   OR (s.post_id IS NULL AND s.last_position IS NOT NULL AND EXISTS (
                                       SELECT 1
                                         FROM beaches b
                                        WHERE b.id = :beachId
                                          AND ST_Contains(b.boundary, s.last_position::geometry)
                                   ))
                               )
                        )
                        """,
                new MapSqlParameterSource()
                        .addValue("userId", userId, Types.OTHER)
                        .addValue("beachId", targetBeachId, Types.OTHER),
                rs -> rs.next() ? rs.getBoolean(1) : false);
        return Boolean.TRUE.equals(onBeach);
    }

    private boolean isBeachInScope(UUID userId, UUID beachId) {
        Boolean allowed = jdbc.query("""
                        SELECT NOT EXISTS (
                                   SELECT 1 FROM user_beach_scopes WHERE user_id = :userId
                               )
                            OR EXISTS (
                                   SELECT 1
                                     FROM user_beach_scopes
                                    WHERE user_id = :userId
                                      AND beach_id = :beachId
                               )
                        """,
                new MapSqlParameterSource()
                        .addValue("userId", userId, Types.OTHER)
                        .addValue("beachId", beachId, Types.OTHER),
                rs -> rs.next() ? rs.getBoolean(1) : false);
        return Boolean.TRUE.equals(allowed);
    }

    /**
     * Liga/desliga a estrutura. Desligar carimba {@code deactivated_at} na
     * primeira vez e guarda o motivo em {@code status_note}; religar limpa a
     * data, mas mantém a nota para o histórico do painel.
     */
    @Transactional
    public StationAdminView setActive(
            UUID actorId, StationKind kind, UUID id, boolean active, String statusNote) {
        String table = tableOf(kind);
        int updated = jdbc.update("""
                        UPDATE %s
                           SET active = :active,
                               deactivated_at = CASE
                                   WHEN :active THEN NULL
                                   ELSE COALESCE(deactivated_at, NOW())
                               END,
                               status_note = CASE
                                   WHEN :active
                                       THEN COALESCE(CAST(:note AS text), status_note)
                                   ELSE CAST(:note AS text)
                               END,
                               updated_at = NOW()
                         WHERE id = :id
                        """.formatted(table),
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("active", active)
                        .addValue("note", statusNote));
        if (updated == 0) {
            throw new StationNotFoundException();
        }
        auditTrail.record(AuditEvent.of(
                actorId,
                active ? AuditActions.STATION_ACTIVATED : AuditActions.STATION_DEACTIVATED,
                AuditEntityTypes.STATION,
                id,
                Map.of("kind", kind.name(), "active", active)));
        events.publishEvent(new PostChanged(id, kind.name(), active));
        return findAdmin(kind, id).orElseThrow(StationNotFoundException::new);
    }

    /**
     * Desativa bases móveis que ficaram ociosas além do prazo configurado.
     *
     * <p>A base móvel continua sendo uma estrutura própria e não é desativada
     * ao encerrar o turno (ADR-028). O que este job corrige é a base esquecida
     * no mapa: sem nenhum plantão aberto por mais de
     * {@code maraberto.operations.mobile-bases.idle-timeout} (padrão 24 h), ela
     * sai do mapa público e da lista de destinos. A idade considera o maior
     * instante entre a última atualização da estrutura e o fim do último
     * plantão, então reposicionar, reativar ou usar a base reinicia o prazo.
     *
     * <p>É soft delete: {@code active=false}, {@code deactivated_at},
     * {@code status_note} e auditoria. Plantões e ocorrências antigos continuam
     * apontando para a mesma linha, e a coordenação/TI pode reativar.
     *
     * @return quantidade de bases desativadas nesta passagem
     */
    @Transactional
    public int deactivateIdleMobileBases() {
        long seconds = Math.max(1, mobileBaseIdleTimeout.toSeconds());
        String note = "Desativada automaticamente após "
                + describeDuration(mobileBaseIdleTimeout) + " sem plantão.";
        List<UUID> deactivated = jdbc.query("""
                        UPDATE mobile_bases b
                           SET active = FALSE,
                               deactivated_at = COALESCE(b.deactivated_at, NOW()),
                               status_note = :note,
                               updated_at = NOW()
                         WHERE b.active
                           AND NOT EXISTS (
                               SELECT 1
                                 FROM shift_sessions s
                                WHERE s.mobile_base_id = b.id
                                  AND s.ended_at IS NULL)
                           AND GREATEST(
                                   b.updated_at,
                                   COALESCE((
                                       SELECT MAX(s.ended_at)
                                         FROM shift_sessions s
                                        WHERE s.mobile_base_id = b.id
                                   ), b.updated_at)
                               ) < NOW() - make_interval(secs => :seconds)
                        RETURNING b.id
                        """,
                new MapSqlParameterSource()
                        .addValue("note", note)
                        .addValue("seconds", seconds),
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class));
        if (deactivated.isEmpty()) {
            return 0;
        }
        for (UUID id : deactivated) {
            events.publishEvent(new PostChanged(id, StationKind.MOBILE.name(), false));
        }
        auditTrail.record(AuditEvent.system(
                AuditActions.STATION_DEACTIVATED,
                AuditEntityTypes.STATION,
                null,
                Map.of(
                        "kind", StationKind.MOBILE.name(),
                        "count", deactivated.size(),
                        "reason", "IDLE_TIMEOUT")));
        return deactivated.size();
    }

    private static String describeDuration(Duration duration) {
        long hours = duration.toHours();
        if (hours >= 1 && duration.toMinutesPart() == 0 && duration.toSecondsPart() == 0) {
            return hours + " h";
        }
        long minutes = duration.toMinutes();
        if (minutes >= 1 && duration.toSecondsPart() == 0) {
            return minutes + " min";
        }
        return Math.max(1, duration.toSeconds()) + " s";
    }

    private java.util.Optional<StationAdminView> findAdmin(StationKind kind, UUID id) {
        return jdbc.query("""
                        SELECT id,
                               kind,
                               name,
                               beach_id,
                               beach_name,
                               ST_Y(location::geometry) AS latitude,
                               ST_X(location::geometry) AS longitude,
                               position_source,
                               position_accuracy_m,
                               position_updated_at,
                               active,
                               deactivated_at,
                               status_note,
                               photo_urls
                          FROM station_catalog
                         WHERE kind = :kind
                           AND id = :id
                        """,
                new MapSqlParameterSource()
                        .addValue("kind", kind.name())
                        .addValue("id", id, Types.OTHER),
                (rs, rowNum) -> adminView(rs)).stream().findFirst();
    }

    /** O posto/base é o alvo do plantão aberto desta pessoa? */
    private boolean ownedByOpenShift(UUID userId, StationKind kind, UUID id) {
        Boolean owns = jdbc.query("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM shift_sessions s
                             WHERE s.user_id = :userId
                               AND s.ended_at IS NULL
                               AND (
                                   (:kind = 'FIXED' AND s.post_id = :id)
                                   OR (:kind = 'MOBILE' AND s.mobile_base_id = :id)
                               )
                        )
                        """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("kind", kind.name())
                        .addValue("id", id),
                rs -> rs.next() ? rs.getBoolean(1) : false);
        return Boolean.TRUE.equals(owns);
    }

    private void attachMedia(StationKind kind, UUID stationId, List<UUID> mediaIds) {
        if (mediaIds.isEmpty()) {
            return;
        }
        String table = kind == StationKind.FIXED ? "lifeguard_post_media" : "mobile_base_media";
        String column = kind == StationKind.FIXED ? "post_id" : "base_id";
        MapSqlParameterSource[] batch = new MapSqlParameterSource[mediaIds.size()];
        for (int index = 0; index < mediaIds.size(); index++) {
            batch[index] = new MapSqlParameterSource()
                    .addValue("stationId", stationId)
                    .addValue("mediaId", mediaIds.get(index))
                    .addValue("displayOrder", index);
        }
        jdbc.batchUpdate("""
                        INSERT INTO %s (%s, media_id, display_order)
                        VALUES (:stationId, :mediaId, :displayOrder)
                        ON CONFLICT (%s, media_id) DO NOTHING
                        """.formatted(table, column, column),
                batch);
    }

    private List<UUID> validatedMediaIds(UUID userId, List<UUID> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        Set<UUID> distinct = new LinkedHashSet<>(requested);
        if (distinct.size() > MAX_PHOTOS) {
            throw new IllegalArgumentException("Uma estrutura aceita no máximo 3 fotos");
        }
        Set<UUID> owned = mediaCatalog.findOwned(userId, distinct);
        if (!owned.containsAll(distinct)) {
            throw new IllegalArgumentException(
                    "Uma das fotos não existe ou foi enviada por outro operador");
        }
        return List.copyOf(distinct);
    }

    private void requireActiveBeach(UUID beachId) {
        Boolean active = jdbc.query(
                "SELECT active FROM beaches WHERE id = :id",
                new MapSqlParameterSource("id", beachId),
                rs -> rs.next() ? rs.getBoolean("active") : null);
        if (!Boolean.TRUE.equals(active)) {
            throw new IllegalArgumentException("Área de banho inexistente ou inativa");
        }
    }

    private static MapSqlParameterSource positionParameters(double latitude, double longitude) {
        return new MapSqlParameterSource()
                .addValue("latitude", latitude)
                .addValue("longitude", longitude);
    }

    private static String tableOf(StationKind kind) {
        return kind == StationKind.FIXED ? "lifeguard_posts" : "mobile_bases";
    }

    private static Instant instant(java.sql.ResultSet rs, String column)
            throws java.sql.SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Double accuracy(java.sql.ResultSet rs, String column)
            throws java.sql.SQLException {
        BigDecimal value = rs.getObject(column, BigDecimal.class);
        return value == null ? null : value.doubleValue();
    }

    private static List<String> photoUrls(java.sql.ResultSet rs) throws java.sql.SQLException {
        java.sql.Array array = rs.getArray("photo_urls");
        if (array == null) {
            return List.of();
        }
        Object value = array.getArray();
        return value instanceof String[] urls ? List.of(urls) : List.of();
    }

    private static StationAdminView adminView(java.sql.ResultSet rs)
            throws java.sql.SQLException {
        String source = rs.getString("position_source");
        return new StationAdminView(
                rs.getObject("id", UUID.class),
                StationKind.valueOf(rs.getString("kind")),
                rs.getString("name"),
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                source == null ? null : StationPositionSource.valueOf(source),
                accuracy(rs, "position_accuracy_m"),
                instant(rs, "position_updated_at"),
                rs.getBoolean("active"),
                instant(rs, "deactivated_at"),
                rs.getString("status_note"),
                photoUrls(rs));
    }
}
