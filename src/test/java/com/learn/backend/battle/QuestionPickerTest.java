package com.learn.backend.battle;

import com.learn.backend.entity.Question;
import com.learn.backend.enums.Difficulty;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionPickerTest {

    private static List<Question> pool(int easy, int medium, int hard) {
        List<Question> out = new ArrayList<>();
        for (int i = 0; i < easy; i++) out.add(q(Difficulty.EASY));
        for (int i = 0; i < medium; i++) out.add(q(Difficulty.MEDIUM));
        for (int i = 0; i < hard; i++) out.add(q(Difficulty.HARD));
        return out;
    }

    private static Question q(Difficulty d) {
        return Question.builder().id(UUID.randomUUID()).difficulty(d).questionText("q").build();
    }

    private static Map<Difficulty, Long> mix(List<Question> qs) {
        return qs.stream().collect(Collectors.groupingBy(Question::getDifficulty, Collectors.counting()));
    }

    @Test
    void balancesDifficultiesWhenThereAreEnoughOfEach() {
        List<Question> picked = new QuestionPicker(new Random(3)).pick(pool(10, 10, 10), 9);
        assertThat(picked).hasSize(9).doesNotHaveDuplicates();
        assertThat(mix(picked)).containsEntry(Difficulty.EASY, 3L)
                .containsEntry(Difficulty.MEDIUM, 3L).containsEntry(Difficulty.HARD, 3L);
    }

    @Test
    void fillsFromOtherDifficultiesWhenOneRunsOut() {
        List<Question> picked = new QuestionPicker(new Random(3)).pick(pool(8, 1, 0), 6);
        assertThat(picked).hasSize(6).doesNotHaveDuplicates();
        assertThat(mix(picked)).containsEntry(Difficulty.MEDIUM, 1L).containsEntry(Difficulty.EASY, 5L);
    }

    @Test
    void usesTheWholeDeckWhenItHasFewerQuestionsThanRequested() {
        List<Question> pool = pool(2, 1, 1);
        List<Question> picked = new QuestionPicker(new Random(3)).pick(pool, 10);
        assertThat(picked).hasSize(4).containsExactlyInAnyOrderElementsOf(pool);
    }

    @Test
    void selectionIsRandom() {
        List<Question> pool = pool(20, 20, 20);
        List<Question> a = new QuestionPicker(new Random(1)).pick(pool, 6);
        List<Question> b = new QuestionPicker(new Random(2)).pick(pool, 6);
        assertThat(a).isNotEqualTo(b);
    }
}
