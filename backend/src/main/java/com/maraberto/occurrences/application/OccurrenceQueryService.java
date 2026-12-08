package com.maraberto.occurrences.application;

import com.maraberto.occurrences.api.OccurrenceCursor;
import com.maraberto.occurrences.api.OccurrenceDetailView;
import com.maraberto.occurrences.api.OccurrencePage;
import com.maraberto.occurrences.api.OccurrenceView;
import com.maraberto.occurrences.domain.OccurrenceNotFoundException;
import com.maraberto.occurrences.domain.OccurrenceStatus;
import com.maraberto.occurrences.infra.OccurrenceRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leitura da ocorrência para o console do operador e da coordenação.
 *
 * <p>O escopo é decidido no servidor (RN15): guarda-vidas vê o que ele mesmo
 * atendeu; coordenação e TI veem tudo. O detalhe decifra o resumo do
 * atendimento, mas nunca os dados de vítima.
 */
@Service
public class OccurrenceQueryService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;

    private final OccurrenceRepository occurrenceRepository;

    public OccurrenceQueryService(OccurrenceRepository occurrenceRepository) {
        this.occurrenceRepository = occurrenceRepository;
    }

    /**
     * Página de ocorrências, da mais recente para a mais antiga.
     *
     * <p>O cursor é o par {@code (occurredAt, number)} da última linha da
     * página anterior. Keyset (e não offset) mantém a janela estável quando uma
     * ocorrência é encerrada entre duas chamadas: o status muda, a chave não.
     */
    @Transactional(readOnly = true)
    public OccurrencePage list(
            UUID userId,
            boolean allScopes,
            OccurrenceStatus status,
            UUID emergencyCallId,
            boolean activeOnly,
            boolean closedOnly,
            boolean ciospPending,
            Instant from,
            Instant to,
            Instant beforeOccurredAt,
            Long beforeNumber,
            int limit) {
        return list(
                userId, allScopes, false, status, emergencyCallId, activeOnly, closedOnly,
                ciospPending, from, to, beforeOccurredAt, beforeNumber, limit);
    }

    @Transactional(readOnly = true)
    public OccurrencePage list(
            UUID userId,
            boolean allScopes,
            boolean bypassTerritorialScope,
            OccurrenceStatus status,
            UUID emergencyCallId,
            boolean activeOnly,
            boolean closedOnly,
            boolean ciospPending,
            Instant from,
            Instant to,
            Instant beforeOccurredAt,
            Long beforeNumber,
            int limit) {
        return list(
                userId, allScopes, bypassTerritorialScope, status, emergencyCallId, activeOnly,
                closedOnly, ciospPending, from, to, null, beforeOccurredAt, beforeNumber, limit);
    }

    @Transactional(readOnly = true)
    public OccurrencePage list(
            UUID userId,
            boolean allScopes,
            boolean bypassTerritorialScope,
            OccurrenceStatus status,
            UUID emergencyCallId,
            boolean activeOnly,
            boolean closedOnly,
            boolean ciospPending,
            Instant from,
            Instant to,
            String query,
            Instant beforeOccurredAt,
            Long beforeNumber,
            int limit) {
        if ((beforeOccurredAt == null) != (beforeNumber == null)) {
            throw new IllegalArgumentException(
                    "Informe beforeOccurredAt e beforeNumber juntos para paginar.");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new IllegalArgumentException(
                    "`from` precisa ser anterior a `to` no filtro por período.");
        }
        int size = clamp(limit);
        // Uma linha a mais decide `hasMore` sem uma segunda consulta de count.
        List<OccurrenceView> rows = occurrenceRepository.findAll(
                userId, allScopes, bypassTerritorialScope, status, emergencyCallId, activeOnly,
                closedOnly, ciospPending, from, to, query, beforeOccurredAt, beforeNumber, size + 1);
        boolean hasMore = rows.size() > size;
        List<OccurrenceView> items = hasMore
                ? List.copyOf(rows.subList(0, size))
                : List.copyOf(rows);
        OccurrenceCursor nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            OccurrenceView last = items.get(items.size() - 1);
            nextCursor = new OccurrenceCursor(last.occurredAt(), last.number());
        }
        return new OccurrencePage(items, nextCursor, hasMore);
    }

    @Transactional(readOnly = true)
    public OccurrenceDetailView get(UUID occurrenceId, UUID userId, boolean allScopes) {
        return get(occurrenceId, userId, allScopes, false);
    }

    @Transactional(readOnly = true)
    public OccurrenceDetailView get(
            UUID occurrenceId, UUID userId, boolean allScopes, boolean bypassTerritorialScope) {
        return OccurrenceViews.detail(occurrenceRepository
                .findDetail(occurrenceId, userId, allScopes, bypassTerritorialScope, false)
                .orElseThrow(() -> new OccurrenceNotFoundException(occurrenceId)));
    }

    private static int clamp(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }
}
