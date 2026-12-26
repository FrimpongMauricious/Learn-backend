package com.learn.backend.battle;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LivePlayerTest {

    @Test
    void initials() {
        assertThat(LivePlayer.initialsOf("ama_owusu")).isEqualTo("AO");
        assertThat(LivePlayer.initialsOf("Kwame")).isEqualTo("KW");
        assertThat(LivePlayer.initialsOf("studious stu")).isEqualTo("SS");
        assertThat(LivePlayer.initialsOf("x")).isEqualTo("X");
        assertThat(LivePlayer.initialsOf("  ")).isEqualTo("?");
    }
}
