package com.watchtogether.web;

import java.time.Instant;

/** Error body returned by every API endpoint. */
public record ApiError(int status, String error, String message, String path, Instant timestamp) {
}
