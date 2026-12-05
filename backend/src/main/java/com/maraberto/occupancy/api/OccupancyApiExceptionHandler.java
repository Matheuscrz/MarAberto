package com.maraberto.occupancy.api;

import com.maraberto.occupancy.domain.OccupancyBeachNotFoundException;
import com.maraberto.occupancy.domain.OccupancyRateLimitedException;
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

@RestControllerAdvice(basePackageClasses = OccupancyController.class)
public class OccupancyApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final MediaType PROBLEM_JSON_UTF8 =
            new MediaType(MediaType.APPLICATION_PROBLEM_JSON, StandardCharsets.UTF_8);

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Identificador da área de banho inválido.");
        problem.setType(URI.create("https://maraberto.org/problems/invalid-parameter"));
        problem.setTitle("Parâmetro inválido");
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .headers(headers)
                .contentType(PROBLEM_JSON_UTF8)
                .body(problem);
    }

    @ExceptionHandler(OccupancyBeachNotFoundException.class)
    public ResponseEntity<Object> handleBeachNotFound(
            OccupancyBeachNotFoundException exception, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                "A área de banho informada não existe.");
        problem.setType(URI.create("https://maraberto.org/problems/beach-not-found"));
        problem.setTitle("Área de banho não encontrada");
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(PROBLEM_JSON_UTF8)
                .body(problem);
    }

    @ExceptionHandler(OccupancyRateLimitedException.class)
    public ResponseEntity<Object> handleRateLimited(
            OccupancyRateLimitedException exception, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS,
                "Limite de amostras de ocupação atingido. Aguarde "
                        + exception.retryAfterSeconds() + " segundo(s) antes de enviar novamente.");
        problem.setType(URI.create("https://maraberto.org/problems/occupancy-rate-limited"));
        problem.setTitle("Muitas amostras em sequência");
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()));
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .headers(headers)
                .contentType(PROBLEM_JSON_UTF8)
                .body(problem);
    }
}
