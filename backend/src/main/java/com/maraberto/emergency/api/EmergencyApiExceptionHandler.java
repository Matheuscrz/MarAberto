package com.maraberto.emergency.api;

import com.maraberto.emergency.domain.EmergencyCallNotFoundException;
import com.maraberto.emergency.domain.SosRateLimitedException;
import com.maraberto.shared.api.FieldValidationError;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice(basePackageClasses = EmergencyCallController.class)
public class EmergencyApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final MediaType PROBLEM_JSON_UTF8 =
            new MediaType(MediaType.APPLICATION_PROBLEM_JSON, StandardCharsets.UTF_8);

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            org.springframework.web.context.request.WebRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.BAD_REQUEST,
                "https://maraberto.org/problems/invalid-request",
                "Requisição inválida",
                "Um ou mais campos não atendem às regras de validação.",
                requestUri(request));
        problem.setProperty("errors", exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldValidationError(error.getField(), error.getDefaultMessage()))
                .toList());
        return response(problem, headers);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            org.springframework.web.context.request.WebRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.BAD_REQUEST,
                "https://maraberto.org/problems/malformed-json",
                "JSON inválido",
                "O corpo da requisição não pôde ser interpretado.",
                requestUri(request));
        return response(problem, headers);
    }

    @ExceptionHandler(EmergencyCallNotFoundException.class)
    protected ResponseEntity<Object> handleEmergencyCallNotFound(
            EmergencyCallNotFoundException exception,
            org.springframework.web.context.request.WebRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.NOT_FOUND,
                "https://maraberto.org/problems/emergency-call-not-found",
                "Chamado não encontrado",
                exception.getMessage(),
                requestUri(request));
        return response(problem, HttpHeaders.EMPTY);
    }

    @ExceptionHandler(SosRateLimitedException.class)
    protected ResponseEntity<Object> handleSosRateLimited(
            SosRateLimitedException exception,
            org.springframework.web.context.request.WebRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.TOO_MANY_REQUESTS,
                "https://maraberto.org/problems/sos-rate-limited",
                "Muitos chamados em sequência",
                "O limite de chamados de emergência foi atingido. Aguarde "
                        + exception.retryAfterSeconds() + " segundo(s) e tente de novo.",
                requestUri(request));
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()));
        return response(problem, headers);
    }

    private ResponseEntity<Object> response(ProblemDetail problem, HttpHeaders headers) {
        return ResponseEntity.status(problem.getStatus())
                .headers(headers)
                .contentType(PROBLEM_JSON_UTF8)
                .body(problem);
    }

    private String requestUri(org.springframework.web.context.request.WebRequest request) {
        return request.getDescription(false).replace("uri=", "");
    }

    private ProblemDetail problem(
            HttpStatus status,
            String type,
            String title,
            String detail,
            String requestUri) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        problem.setInstance(URI.create(requestUri));
        return problem;
    }

}
