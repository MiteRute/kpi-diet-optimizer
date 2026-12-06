package com.dietoptimizer.price.silpo;

public class SilpoMcpException extends RuntimeException {

    private final int httpStatus;

    public SilpoMcpException(String message) {
        this(message, -1, null);
    }

    public SilpoMcpException(String message, Throwable cause) {
        this(message, -1, cause);
    }

    public SilpoMcpException(String message, int httpStatus) {
        this(message, httpStatus, null);
    }

    public SilpoMcpException(String message, int httpStatus, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
