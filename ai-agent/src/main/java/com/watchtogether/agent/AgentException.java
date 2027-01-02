package com.watchtogether.agent;

/** The agent itself could not do its job; says nothing about the tested application. */
class AgentException extends RuntimeException {

    AgentException(String message) {
        super(message);
    }

    AgentException(String message, Throwable cause) {
        super(message, cause);
    }
}
