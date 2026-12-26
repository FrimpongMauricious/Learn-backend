package com.learn.backend.battle;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RankingTest {

    @Test
    void higherScoreRanksFirst() {
        Map<String, Integer> r = Ranking.rank(List.of(
                new Ranking.Entry<>("a", 900, 5_000),
                new Ranking.Entry<>("b", 1_800, 9_000),
                new Ranking.Entry<>("c", 0, 1_000)));
        assertThat(r).containsEntry("b", 1).containsEntry("a", 2).containsEntry("c", 3);
    }

    @Test
    void equalScoreIsBrokenByLowerTotalAnswerTime() {
        Map<String, Integer> r = Ranking.rank(List.of(
                new Ranking.Entry<>("slow", 1_500, 12_000),
                new Ranking.Entry<>("fast", 1_500, 4_000)));
        assertThat(r).containsEntry("fast", 1).containsEntry("slow", 2);
    }

    @Test
    void fullTiesShareARankAndTheNextRankIsSkipped() {
        Map<String, Integer> r = Ranking.rank(List.of(
                new Ranking.Entry<>("a", 1_000, 3_000),
                new Ranking.Entry<>("b", 1_000, 3_000),
                new Ranking.Entry<>("c", 500, 3_000),
                new Ranking.Entry<>("d", 500, 3_000),
                new Ranking.Entry<>("e", 0, 3_000)));
        assertThat(r).containsEntry("a", 1).containsEntry("b", 1)
                .containsEntry("c", 3).containsEntry("d", 3)
                .containsEntry("e", 5);
    }

    @Test
    void everyoneTiedAtTheStartIsFirst() {
        Map<String, Integer> r = Ranking.rank(List.of(
                new Ranking.Entry<>("a", 0, 0), new Ranking.Entry<>("b", 0, 0)));
        assertThat(r.values()).containsOnly(1);
    }
}
