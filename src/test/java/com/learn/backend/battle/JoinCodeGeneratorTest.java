package com.learn.backend.battle;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JoinCodeGeneratorTest {

    @Test
    void codesAreFiveCharsFromTheUnambiguousAlphabet() {
        JoinCodeGenerator gen = new JoinCodeGenerator(new Random(42));
        for (int i = 0; i < 2_000; i++) {
            String code = gen.generate(c -> false);
            assertThat(code).hasSize(5).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{5}");
            assertThat(code).doesNotContain("0", "O", "1", "I");
        }
    }

    @Test
    void alphabetHas32SymbolsAndNoLookAlikes() {
        assertThat(JoinCodeGenerator.ALPHABET).hasSize(32).doesNotContain("0", "O", "1", "I");
        assertThat(JoinCodeGenerator.ALPHABET.chars().distinct().count()).isEqualTo(32);
    }

    @Test
    void retriesUntilACodeIsFree() {
        JoinCodeGenerator gen = new JoinCodeGenerator(new Random(7));
        Set<String> rejected = new HashSet<>();
        AtomicInteger calls = new AtomicInteger();
        String code = gen.generate(c -> {
            if (calls.incrementAndGet() <= 3) {
                rejected.add(c);
                return true; // pretend the first three are in use
            }
            return false;
        });
        assertThat(calls.get()).isEqualTo(4);
        assertThat(rejected).doesNotContain(code);
    }

    @Test
    void givesUpAfterTooManyCollisions() {
        JoinCodeGenerator gen = new JoinCodeGenerator(new Random(1));
        assertThatThrownBy(() -> gen.generate(c -> true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void normalizeIsCaseInsensitiveAndTrims() {
        assertThat(JoinCodeGenerator.normalize("  k7qxm ")).isEqualTo("K7QXM");
        assertThat(JoinCodeGenerator.normalize(null)).isEmpty();
    }
}
