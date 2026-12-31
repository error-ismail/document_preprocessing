package com.example.preprocess.exception;

import org.springframework.http.HttpStatus;
public class ServiceBusyException extends ApiException {
    public ServiceBusyException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}