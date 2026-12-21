package com.maraberto.analytics.api;

import com.maraberto.analytics.domain.AnalyticsReportNotReadyException;
import com.maraberto.analytics.domain.AnalyticsReportNotFoundException;
import com.maraberto.analytics.domain.AnalyticsReportRateLimitException;
import com.maraberto.analytics.domain.InvalidAnalyticsQueryException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Erros das consultas de analytics em RFC 9457.
 */
@RestControllerAdvice(basePackageClasses = ManagementAnalyticsController.class)
public class AnalyticsApiExceptionHandler extends ResponseEntityExceptionHandler {

    public static final String INVALID_QUERY = "https://maraberto.org/problems/invalid-analytics-query";

    private static final MediaType PROBLEM_JSON_UTF8 =
            new MediaType(MediaType.APPLICATION_PROBLEM_JSON, StandardCharsets.UTF_8);

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        return response(problem(
                HttpStatus.BAD_REQUEST,
                "https://maraberto.org/problems/invalid-parameter",
                "Parâmetro inválido",
                "Um ou mais parâmetros de consulta têm formato inválido.",
                request), headers);
    }

    @ExceptionHandler(InvalidAnalyticsQueryException.class)
    public ResponseEntity<Object> handleInvalidQuery(
            InvalidAnalyticsQueryException exception,
            WebRequest request) {
        return response(problem(
                HttpStatus.BAD_REQUEST,
                INVALID_QUERY,
                "Consulta analítica inválida",
                exception.getMessage(),
                request), new HttpHeaders());
    }

    @ExceptionHandler(AnalyticsReportNotFoundException.class)
    public ResponseEntity<Object> handleReportNotFound(
            AnalyticsReportNotFoundException exception,
            WebRequest request) {
        return response(problem(
                HttpStatus.NOT_FOUND,
                "https://maraberto.org/problems/analytics-report-not-found",
                "Relatório não encontrado",
                exception.getMessage(),
                request), new HttpHeaders());
    }

    @ExceptionHandler(AnalyticsReportNotReadyException.class)
    public ResponseEntity<Object> handleReportNotReady(
            AnalyticsReportNotReadyException exception,
            WebRequest request) {
        return response(problem(
                exception.expired() ? HttpStatus.GONE : HttpStatus.CONFLICT,
                exception.expired()
                        ? "https://maraberto.org/problems/analytics-report-expired"
                        : "https://maraberto.org/problems/analytics-report-not-ready",
                exception.expired() ? "Relatório expirado" : "Relatório ainda não está pronto",
                exception.getMessage(),
                request), new HttpHeaders());
    }

    @ExceptionHandler(AnalyticsReportRateLimitException.class)
    public ResponseEntity<Object> handleReportRateLimited(
            AnalyticsReportRateLimitException exception,
            WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()));
        headers.set(HttpHeaders.CACHE_CONTROL, "no-store");
        return response(problem(
                HttpStatus.TOO_MANY_REQUESTS,
                "https://maraberto.org/problems/rate-limit-exceeded",
                "Limite de relatórios excedido",
                exception.getMessage(),
                request), headers);
    }

    private ResponseEntity<Object> response(ProblemDetail problem, HttpHeaders headers) {
        return ResponseEntity.status(problem.getStatus())
                .headers(headers)
                .contentType(PROBLEM_JSON_UTF8)
                .body(problem);
    }

    private ProblemDetail problem(
            HttpStatus status,
            String type,
            String title,
            String detail,
            WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));
        return problem;
    }
}
