package com.aemtools.aem.emulator;

final class RequestException extends RuntimeException {
    private final int status;

    RequestException(int status, String message) {
        super(message);
        this.status = status;
    }

    int status() {
        return status;
    }
}
