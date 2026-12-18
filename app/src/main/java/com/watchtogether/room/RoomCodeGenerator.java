package com.watchtogether.room;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Random;
import java.util.function.Predicate;

/** Generates short, readable, unused room codes. */
@Component
public class RoomCodeGenerator {

    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int LENGTH = 6;
    public static final int MAX_ATTEMPTS = 20;

    private final Random random;

    public RoomCodeGenerator() {
        this(new SecureRandom());
    }

    public RoomCodeGenerator(Random random) {
        this.random = random;
    }

    /** @param taken tells whether a code is already in use */
    public String generate(Predicate<String> taken) {
        throw new UnsupportedOperationException("not implemented");
    }

    public static boolean isValid(String code) {
        throw new UnsupportedOperationException("not implemented");
    }
}
