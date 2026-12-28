package com.learn.backend.battle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class OptionOrderTest {

    private static final UUID BATTLE = UUID.fromString("3f1c2a9e-7b4d-4e8a-9c21-5d6e7f809a1b");
    private static final List<String> OPTIONS = List.of("FCFS", "Round robin", "SJF", "Priority");

    @Test
    void sameBattleAndIndexGiveTheSameOrder() {
        List<String> first = OptionOrder.forBattle(BATTLE, 3, OPTIONS);

        assertThat(OptionOrder.forBattle(BATTLE, 3, OPTIONS)).isEqualTo(first);
        assertThat(OptionOrder.forBattle(UUID.fromString(BATTLE.toString()), 3, List.copyOf(OPTIONS)))
                .isEqualTo(first); // e.g. recomputed after a restart
    }

    @Test
    void orderDependsOnTheBattleAndTheQuestionIndex() {
        Set<List<String>> orders = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            orders.add(OptionOrder.forBattle(BATTLE, i, OPTIONS));
            orders.add(OptionOrder.forBattle(UUID.nameUUIDFromBytes(("battle" + i).getBytes()), 0, OPTIONS));
        }
        assertThat(orders.size()).isGreaterThan(5);
    }

    @Test
    void onlyTheOrderChangesNeverTheText() {
        for (int i = 0; i < 20; i++) {
            assertThat(OptionOrder.forBattle(BATTLE, i, OPTIONS)).containsExactlyInAnyOrderElementsOf(OPTIONS);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"All of the above", "NONE OF THE ABOVE", "None of the above.", "Both A and C",
            "both FCFS and SJF", "A and C only", "1 and 3 only."})
    void orderDependentOptionsKeepTheStoredOrder(String special) {
        List<String> options = List.of("FCFS", "Round robin", "SJF", special);

        for (int i = 0; i < 20; i++) {
            assertThat(OptionOrder.forBattle(BATTLE, i, options)).isEqualTo(options);
        }
    }

    @Test
    void ordinaryOptionsMentioningAndOrBothAreStillShuffled() {
        List<String> options = List.of("Read and write", "Both directions are possible later", "SJF", "Only FCFS");
        Set<List<String>> orders = new HashSet<>();
        IntStream.range(0, 20).forEach(i -> orders.add(OptionOrder.forBattle(BATTLE, i, options)));

        assertThat(orders.size()).isGreaterThan(1);
    }

    @Test
    void allNumericOptionsAreSortedAscending() {
        assertThat(OptionOrder.forBattle(BATTLE, 0, List.of("16", "2", "8", "4"))).containsExactly("2", "4", "8", "16");
        assertThat(OptionOrder.forBattle(BATTLE, 1, List.of("1,000", "-3", "2.5", "10%")))
                .containsExactly("-3", "2.5", "10%", "1,000");
        assertThat(OptionOrder.forBattle(BATTLE, 2, List.of("0.5", ".25", "1"))).containsExactly(".25", "0.5", "1");
    }

    @Test
    void partlyNumericOptionsAreShuffledNotSorted() {
        List<String> options = List.of("4 ms", "2", "8", "16");
        Set<List<String>> orders = new HashSet<>();
        IntStream.range(0, 20).forEach(i -> orders.add(OptionOrder.forBattle(BATTLE, i, options)));

        assertThat(orders.size()).isGreaterThan(1);
    }
}
