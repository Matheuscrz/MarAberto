package com.maraberto.shared.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Filtro HTTP nativo para idempotência via cabeçalho {@code Idempotency-Key}.
 *
 * <p>Retrocompatível: atua apenas quando o cliente envia {@code Idempotency-Key}
 * em rotas de escrita de campo cobertas ({@code POST} em bandeiras, estruturas,
 * zonas de risco e upload de mídia). Executa após a cadeia de segurança para
 * isolar as chaves por {@code actor_id} autenticado.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotency-Replayed";

    private static final int MAX_CACHED_BODY_BYTES = 256 * 1024;
    private static final Pattern KEY_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{8,128}$");
    private static final Set<String> COVERED_POST_PATHS = Set.of(
            "/api/v1/operations/flags",
            "/api/v1/operations/stations",
            "/api/v1/operations/risk-zones",
            "/api/v1/media");

    private final IdempotencyStore store;

    public IdempotencyFilter(IdempotencyStore store) {
        this.store = store;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String rawKey = request.getHeader(HEADER_NAME);
        if (rawKey == null || rawKey.isBlank()) {
            return true;
        }
        return !COVERED_POST_PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawKey = request.getHeader(HEADER_NAME).trim();
        if (!KEY_PATTERN.matcher(rawKey).matches()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(
                    "{\"type\":\"https://maraberto.org/problems/invalid-request\","
                            + "\"title\":\"Idempotency-Key inválida\","
                            + "\"status\":400,"
                            + "\"detail\":\"Use um identificador de 8 a 128 caracteres (UUID recomendado).\"}");
            return;
        }

        String keyHash = sha256(rawKey);
        String actorId = auth.getName();
        String method = request.getMethod();
        String path = request.getRequestURI();

        Optional<IdempotencyStore.StoredResponse> existing =
                store.findValid(keyHash, actorId, method, path);
        if (existing.isPresent()) {
            IdempotencyStore.StoredResponse cached = existing.get();
            response.setStatus(cached.statusCode());
            if (cached.contentType() != null && !cached.contentType().isBlank()) {
                response.setContentType(cached.contentType());
            }
            response.setHeader(REPLAYED_HEADER, "true");
            response.getWriter().write(cached.responseBody());
            return;
        }

        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        filterChain.doFilter(request, wrapped);

        int status = wrapped.getStatus();
        byte[] bodyBytes = wrapped.getContentAsByteArray();
        if (status >= 200 && status < 300 && bodyBytes.length <= MAX_CACHED_BODY_BYTES) {
            String body = new String(bodyBytes, StandardCharsets.UTF_8);
            store.save(keyHash, actorId, method, path, status, wrapped.getContentType(), body);
        }
        wrapped.copyBodyToResponse();
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }
}
