package com.learn.backend.battle;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An old deck stores every correct answer first. In a 20-question battle the published order must move it around,
 * keep its text (so marking is unchanged), and be the same order everything else in the battle reads.
 */
class LiveGameOptionOrderTest {

    private static final UUID BATTLE = UUID.fromString("9a7b6c5d-4e3f-4a1b-8c2d-1e0f9a8b7c6d");

    private static LiveGame game(UUID battleId, int questionCount) {
        List<LiveQuestion> questions = new ArrayList<>();
        for (int i = 0; i < questionCount; i++) {
            questions.add(new LiveQuestion(UUID.randomUUID(), "Question " + i,
                    List.of("Right " + i, "Wrong A" + i, "Wrong B" + i, "Wrong C" + i), "EASY", "Right " + i));
        }
        LivePlayer alice = new LivePlayer(UUID.randomUUID(), "alice", 0, true);
        return new LiveGame(battleId, UUID.randomUUID(), "ABCDE", alice.userId, "Deck", questionCount, 15,
                questions, List.of(alice));
    }

    @Test
    void correctPositionVariesAcrossA20QuestionBattle() {
        List<LiveQuestion> questions = game(BATTLE, 20).getQuestions();

        Set<Integer> positions = new HashSet<>();
        int stillFirst = 0;
        for (LiveQuestion q : questions) {
            int pos = q.options().indexOf(q.correctAnswer());
            assertThat(pos).isNotNegative(); // the correct answer's text is unchanged and still an option
            positions.add(pos);
            stillFirst += pos == 0 ? 1 : 0;
        }
        assertThat(positions).hasSizeGreaterThanOrEqualTo(3);
        assertThat(stillFirst).isLessThan(12);
    }

    @Test
    void sameBattleGivesTheSameOrderEveryTime() {
        List<LiveQuestion> a = game(BATTLE, 20).getQuestions();
        List<LiveQuestion> b = game(BATTLE, 20).getQuestions();

        for (int i = 0; i < 20; i++) {
            assertThat(b.get(i).options()).isEqualTo(a.get(i).options());
        }
    }

    @Test
    void thePublishedQuestionUsesTheBattleOrderAndHidesTheAnswer() {
        LiveGame game = game(BATTLE, 5);

        for (int i = 0; i < 5; i++) {
            LiveQuestion q = game.getQuestions().get(i);
            assertThat(BattlePayloads.question(q).get("options")).isEqualTo(q.options());
            assertThat(BattlePayloads.question(q)).doesNotContainKey("correctAnswer");
            assertThat(q.correctAnswer()).isEqualTo("Right " + i);
        }
    }
}
