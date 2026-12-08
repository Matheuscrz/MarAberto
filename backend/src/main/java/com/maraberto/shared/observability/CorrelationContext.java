package com.maraberto.shared.observability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;

/**
 * Chaves e utilitários de correlação para logs estruturados (ADR-032).
 *
 * <p>Há dois níveis de identificação:
 *
 * <ul>
 *   <li>{@code traceId} identifica a requisição HTTP ou a execução de um job.
 *       É o valor que a trilha de auditoria já grava em {@code audit_log.trace_id};</li>
 *   <li>{@code correlationId} identifica a operação de negócio. No SOS é o
 *       {@code traceId} da abertura, persistido em {@code emergency_calls} e
 *       {@code emergency_outbox_events} para atravessar outbox, RabbitMQ,
 *       STOMP/Push, ACK e escalonamento.</li>
 * </ul>
 *
 * <p>A herança de MDC <strong>não</strong> existe entre virtual threads nem
 * entre threads de consumidores: cada etapa reaplica o contexto explicitamente
 * com {@link #scope()} e {@link #apply(String, String)}.
 */
public final class CorrelationContext {

    public static final String TRACE_ID = "traceId";
    public static final String CORRELATION_ID = "correlationId";
    public static final String CALL_ID = "callId";
    public static final String DISPATCH_ID = "dispatchId";
    public static final String OUTBOX_EVENT_ID = "outboxEventId";
    public static final String JOB = "job";
    public static final String RUN_ID = "runId";
    public static final String STAGE = "stage";
    public static final String CATEGORY = "category";
    public static final String OUTCOME = "outcome";

    /** Mesmo formato aceito pelos headers para evitar injeção de log. */
    private static final java.util.regex.Pattern SAFE_ID =
            java.util.regex.Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private CorrelationContext() {
    }

    public static String traceId() {
        return MDC.get(TRACE_ID);
    }

    public static String correlationId() {
        return MDC.get(CORRELATION_ID);
    }

    /**
     * Correlação da operação ou, na ausência dela, o trace atual. Jobs sem
     * operação de negócio usam o próprio trace para não deixar o campo vazio.
     */
    public static String correlationIdOrTrace() {
        String correlationId = MDC.get(CORRELATION_ID);
        return correlationId != null && !correlationId.isBlank()
                ? correlationId
                : MDC.get(TRACE_ID);
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static boolean isSafe(String value) {
        return value != null && SAFE_ID.matcher(value).matches();
    }

    /** Aceita o valor apenas se for seguro; caso contrário gera um UUID. */
    public static String safeOrDefault(String candidate) {
        return isSafe(candidate) ? candidate : newId();
    }

    /** Coloca o campo no MDC apenas quando o valor é seguro; {@code null} remove. */
    public static void apply(String key, String value) {
        if (value == null || value.isBlank()) {
            MDC.remove(key);
            return;
        }
        MDC.put(key, isSafe(value) ? value : newId());
    }

    /**
     * Abre um escopo que restaura o MDC anterior ao fechar. Use sempre em
     * {@code try-with-resources} para não vazar contexto entre requisições ou
     * mensagens processadas na mesma thread.
     */
    public static Scope scope() {
        return new Scope();
    }

    /**
     * Escopo de execução de job: grava {@code job} e um {@code runId} próprio e
     * usa o mesmo valor como {@code traceId}, já que não há requisição HTTP.
     */
    public static Scope jobScope(String jobName) {
        String runId = newId();
        return scope()
                .put(JOB, jobName)
                .put(RUN_ID, runId)
                .put(TRACE_ID, runId);
    }

    public static final class Scope implements AutoCloseable {

        private final Map<String, String> previous = new LinkedHashMap<>();
        private boolean closed;

        private Scope() {
        }

        public Scope put(String key, String value) {
            if (!previous.containsKey(key)) {
                previous.put(key, MDC.get(key));
            }
            CorrelationContext.apply(key, value);
            return this;
        }

        public String runId() {
            return MDC.get(RUN_ID);
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            previous.forEach((key, value) -> {
                if (value == null) {
                    MDC.remove(key);
                } else {
                    MDC.put(key, value);
                }
            });
        }
    }
}
