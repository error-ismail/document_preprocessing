package com.example.preprocess.exceptionhandler;

import com.example.preprocess.exception.ApiException;
import com.example.preprocess.exception.ServiceBusyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApi(ApiException e) {
        var response = ResponseEntity.status(e.getStatus());
        if (e instanceof ServiceBusyException) {
            log.warn("Request rejected: {}", e.getMessage());
            response.header(HttpHeaders.RETRY_AFTER, "5");
        }
        else if (e.getStatus().is5xxServerError()) {
            log.error("Request failed: {}", e.getMessage(), e);
        }
        else {
            log.warn("Request failed: {}", e.getMessage());
        }
        return response.body(ProblemDetail.forStatusAndDetail(e.getStatus(), e.getMessage()));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, "Unexpected server error"));
    }
}