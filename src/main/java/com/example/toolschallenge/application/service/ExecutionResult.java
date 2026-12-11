package com.example.toolschallenge.application.service;

public record ExecutionResult<T>(int httpStatus, T body, boolean idempotentReplay) {
}
