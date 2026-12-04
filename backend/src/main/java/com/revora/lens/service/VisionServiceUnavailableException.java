package com.revora.lens.service;

public class VisionServiceUnavailableException extends RuntimeException {
    public VisionServiceUnavailableException(String message) {
        super(message);
    }

    public VisionServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
