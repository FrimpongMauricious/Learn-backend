package com.learn.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.backend.battle.AnswerRecord;
import com.learn.backend.battle.BattleResultSink;
import com.learn.backend.battle.LiveGame;
import com.learn.backend.battle.LivePlayer;
import com.learn.backend.battle.LiveQuestion;
import com.learn.backend.dto.response.BattleResultsResponse;
import com.learn.backend.entity.Battle;
import com.learn.backend.entity.BattleParticipant;
import com.learn.backend.entity.QuizAttempt;
import com.learn.backend.enums.BattleStatus;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.QuizAttemptRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persists finished battles (called by the engine) and serves GET /api/battles/{id}/results. */
@Service
@RequiredArgsConstructor
public class BattleResultsService implements BattleResultSink {

    private static final Logger log = LoggerFactory.getLogger(BattleResultsService.class);

    private final BattleRepository battleRepository;
    private final BattleParticipantRepository participantRepository;
    private final QuizAttemptRepository quizAttemptRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** One entry per question in a participant's answersJson. */
    public record StoredAnswer(int index, UUID questionId, String questionText, List<String> options,
                               String difficulty, String correctAnswer, String option, boolean correct,
                               int points, Long answerMs) {
    }

    @Override
    @Transactional
    public void persistResults(LiveGame game) {
        Battle battle = battleRepository.findByIdForUpdate(game.getBattleId()).orElse(null);
        if (battle == null) {
            log.warn("Battle {} finished but no longer exists in the database; results not saved",
                    game.getBattleId());
            return;
        }
        Instant now = clock.instant();
        battle.setStatus(BattleStatus.COMPLETED);
        battle.setEndedAt(now);

        Map<UUID, LivePlayer> players = game.getPlayers();
        for (BattleParticipant participant : participantRepository.findWithUserByBattleId(battle.getId())) {
            LivePlayer p = players.get(participant.getUser().getId());
            if (p == null) {
                continue;
            }
            String answersJson = toJson(answersOf(game, p));
            participant.setFinalScore(p.getScore());
            participant.setRank(p.getRank());
            participant.setCorrectCount(p.getCorrectCount());
            participant.setBestStreak(p.getBestStreak());
            participant.setAvgAnswerMs(p.avgAnswerMs());
            participant.setAnswersJson(answersJson);

            // Battle play counts toward the user's quiz history (score = number correct, like solo quizzes).
            Map<String, Object> attemptJson = new LinkedHashMap<>();
            attemptJson.put("source", "battle");
            attemptJson.put("battleId", battle.getId());
            attemptJson.put("answers", answersOf(game, p));
            quizAttemptRepository.save(QuizAttempt.builder()
                    .user(participant.getUser())
                    .deck(battle.getDeck())
                    .score(p.getCorrectCount())
                    .answersJson(toJson(attemptJson))
                    .completedAt(now)
                    .build());
        }
    }

    @Transactional(readOnly = true)
    public BattleResultsResponse results(Battle battle, UUID userId) {
        if (battle.getStatus() != BattleStatus.COMPLETED) {
            throw new ConflictException("Results are available once the battle has finished (status: "
                    + battle.getStatus() + ")");
        }
        List<BattleParticipant> participants = participantRepository.findWithUserByBattleId(battle.getId());

        List<BattleResultsResponse.PlayerResult> ranking = participants.stream()
                .sorted(Comparator.comparingInt(BattleParticipant::getRank)
                        .thenComparing(bp -> bp.getSeat() == null ? 0 : bp.getSeat()))
                .map(bp -> BattleResultsResponse.PlayerResult.builder()
                        .userId(bp.getUser().getId())
                        .name(bp.getUser().getUsername())
                        .rank(bp.getRank())
                        .score(bp.getFinalScore())
                        .correctCount(nz(bp.getCorrectCount()))
                        .bestStreak(nz(bp.getBestStreak()))
                        .avgAnswerMs(bp.getAvgAnswerMs())
                        .left(bp.getLeftAt() != null)
                        .build())
                .toList();

        List<StoredAnswer> mine = participants.stream()
                .filter(bp -> bp.getUser().getId().equals(userId))
                .findFirst()
                .map(bp -> fromJson(bp.getAnswersJson()))
                .orElse(List.of());
        List<BattleResultsResponse.QuestionReview> questions = mine.stream()
                .map(a -> BattleResultsResponse.QuestionReview.builder()
                        .index(a.index())
                        .questionId(a.questionId())
                        .text(a.questionText())
                        .options(a.options())
                        .difficulty(a.difficulty())
                        .correctAnswer(a.correctAnswer())
                        .yourAnswer(a.option())
                        .yourCorrect(a.correct())
                        .yourPoints(a.points())
                        .yourAnswerMs(a.answerMs())
                        .build())
                .toList();

        return BattleResultsResponse.builder()
                .battleId(battle.getId())
                .deckId(battle.getHost().getId().equals(userId) ? battle.getDeck().getId() : null)
                .deckTitle(battle.getDeck().getTitle())
                .questionCount(nz(battle.getQuestionCount()))
                .secondsPerQuestion(nz(battle.getSecondsPerQuestion()))
                .endedAt(battle.getEndedAt())
                .ranking(ranking)
                .questions(questions)
                .build();
    }

    private static List<StoredAnswer> answersOf(LiveGame game, LivePlayer p) {
        List<StoredAnswer> out = new ArrayList<>();
        List<LiveQuestion> questions = game.getQuestions();
        for (int i = 0; i < questions.size(); i++) {
            LiveQuestion q = questions.get(i);
            AnswerRecord a = p.answerAt(i);
            out.add(new StoredAnswer(i, q.id(), q.text(), q.options(), q.difficulty(), q.correctAnswer(),
                    a == null ? null : a.option(), a != null && a.correct(), a == null ? 0 : a.points(),
                    a == null ? null : a.answerMs()));
        }
        return out;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise battle answers", e);
        }
    }

    private List<StoredAnswer> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.warn("Unreadable answersJson: {}", e.getOriginalMessage());
            return List.of();
        }
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
