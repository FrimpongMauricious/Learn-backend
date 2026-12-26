package com.learn.backend.battle;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/** 5-character join codes without look-alike characters (no 0/O, 1/I). */
@Component
public class JoinCodeGenerator {

    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int LENGTH = 5;
    static final int MAX_ATTEMPTS = 20;

    private final RandomGenerator random;

    @Autowired
    public JoinCodeGenerator() {
        this(new SecureRandom());
    }

    public JoinCodeGenerator(RandomGenerator random) {
        this.random = random;
    }

    /**
     * Returns a code for which {@code inUse} is false (i.e. not used by any non-finished battle), retrying on
     * collision. With 32^5 (about 33.5 million) codes, collisions are rare.
     */
    public String generate(Predicate<String> inUse) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String code = randomCode();
            if (!inUse.test(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Could not generate a unique join code after " + MAX_ATTEMPTS + " attempts");
    }

    String randomCode() {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Codes are case-insensitive: users may type them in lower case. */
    public static String normalize(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }
}
