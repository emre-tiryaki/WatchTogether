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
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            StringBuilder code = new StringBuilder(LENGTH);
            for (int i = 0; i < LENGTH; i++) {
                code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            if (!taken.test(code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("could not find a free room code");
    }

    public static boolean isValid(String code) {
        return code != null && code.length() == LENGTH
                && code.chars().allMatch(ch -> ALPHABET.indexOf(ch) >= 0);
    }
}
