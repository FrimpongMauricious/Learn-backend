package com.learn.backend.battle;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BattleRulesTest {

    @Test
    void correctAnswerPointsScaleFrom1000DownTo500() {
        assertThat(BattleRules.points(true, 0, 15)).isEqualTo(1000);
        assertThat(BattleRules.points(true, 7_500, 15)).isEqualTo(750);
        assertThat(BattleRules.points(true, 3_000, 10)).isEqualTo(850);
        assertThat(BattleRules.points(true, 15_000, 15)).isEqualTo(500);
    }

    @Test
    void pointsAreRoundedAndClamped() {
        // 500 * (1 - 1/15000) = 499.966... -> 500 -> 1000 total
        assertThat(BattleRules.points(true, 1, 15)).isEqualTo(1000);
        // 500 * (1 - 4/15000) = 499.866... rounds to 500
        assertThat(BattleRules.points(true, 4, 15)).isEqualTo(1000);
        // 500 * (1 - 1001/10000) = 449.95 -> 450
        assertThat(BattleRules.points(true, 1_001, 10)).isEqualTo(950);
        // Late answers within the grace period: never below 500.
        assertThat(BattleRules.points(true, 15_300, 15)).isEqualTo(500);
        // Negative elapsed (clock oddities) can't exceed 1000.
        assertThat(BattleRules.points(true, -50, 15)).isEqualTo(1000);
    }

    @Test
    void wrongAnswersScoreZero() {
        assertThat(BattleRules.points(false, 0, 15)).isZero();
        assertThat(BattleRules.points(false, 9_000, 15)).isZero();
    }

    @Test
    void settingsRanges() {
        assertThatCode(() -> BattleRules.validateRanges(3, 10)).doesNotThrowAnyException();
        assertThatCode(() -> BattleRules.validateRanges(20, 30)).doesNotThrowAnyException();
        assertThatThrownBy(() -> BattleRules.validateRanges(2, 15))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("questionCount");
        assertThatThrownBy(() -> BattleRules.validateRanges(21, 15))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("questionCount");
        assertThatThrownBy(() -> BattleRules.validateRanges(10, 9))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("secondsPerQuestion");
        assertThatThrownBy(() -> BattleRules.validateRanges(10, 31))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("secondsPerQuestion");
    }

    @Test
    void settingsCannotAskForMoreQuestionsThanTheDeckHas() {
        assertThatCode(() -> BattleRules.validateSettings(8, 20, 8)).doesNotThrowAnyException();
        assertThatThrownBy(() -> BattleRules.validateSettings(9, 20, 8))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("questionCount must be at most 8 (the number of questions in the deck)");
        // Range errors are reported first.
        assertThatThrownBy(() -> BattleRules.validateSettings(25, 20, 30))
                .hasMessageContaining("between 3 and 20");
    }
}
