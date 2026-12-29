package com.feiniu.player;

/** Error raised by the Feiniu (fnOS) media API or by the network layer. */
public class ApiException extends Exception {
    private final int code;
    private final int httpStatus;
    private final boolean network;

    public ApiException(String message, int code) {
        this(message, code, 0, false, null);
    }

    public ApiException(String message, Throwable cause) {
        this(message, 0, 0, true, cause);
    }

    public ApiException(String message, int code, int httpStatus, boolean network, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.httpStatus = httpStatus;
        this.network = network;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public boolean isNetworkError() {
        return network;
    }

    public boolean isSessionExpired() {
        return code == -2;
    }

    public boolean isPasswordIncorrect() {
        return code == -15;
    }
}
