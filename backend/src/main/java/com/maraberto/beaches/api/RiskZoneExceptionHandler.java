package com.maraberto.beaches.api;

import com.maraberto.beaches.application.BeachNotFoundException;
import com.maraberto.beaches.domain.RiskZoneInvalidException;
import com.maraberto.beaches.domain.RiskZoneNotFoundException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/** Erros de validação e busca na gestão de zonas de risco em RFC 9457. */
@RestControllerAdvice(basePackageClasses = RiskZoneManagementController.class)
public class RiskZoneExceptionHandler {

    @ExceptionHandler(RiskZoneInvalidException.class)
    public ResponseEntity<Object> handleInvalid(
            RiskZoneInvalidException exception, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "zona-risco-invalida",
                "Zona de risco inválida", exception.getMessage(), request);
    }

    @ExceptionHandler(RiskZoneNotFoundException.class)
    public ResponseEntity<Object> handleNotFound(
            RiskZoneNotFoundException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "zona-risco-nao-encontrada",
                "Zona de risco não encontrada", exception.getMessage(), request);
    }

    @ExceptionHandler(BeachNotFoundException.class)
    public ResponseEntity<Object> handleBeachNotFound(
            BeachNotFoundException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "praia-nao-encontrada",
                "Área de banho não encontrada", exception.getMessage(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(
            AccessDeniedException exception, WebRequest request) {
        return problem(HttpStatus.FORBIDDEN, "zona-risco-sem-permissao",
                "Operação não permitida", exception.getMessage(), request);
    }

    private static ResponseEntity<Object> problem(
            HttpStatus status, String type, String title, String detail, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://maraberto.org/problems/" + type));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
