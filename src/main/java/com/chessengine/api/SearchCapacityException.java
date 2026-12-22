package com.chessengine.api;

/** Raised when admission control rejects a request to protect service latency and memory. */
public class SearchCapacityException extends RuntimeException {
    public SearchCapacityException(String message) {
        super(message);
    }
}
