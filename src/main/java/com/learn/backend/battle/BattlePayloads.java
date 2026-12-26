package com.learn.backend.battle;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the RTDB node shapes. The same builders feed GET /api/battles/{id}, so the recovery snapshot always
 * matches what phones see in the database. All times are server epoch milliseconds.
 */
public final class BattlePayloads {

    private BattlePayloads() {
    }

    public static String battlePath(UUID battleId) {
        return "battles/" + battleId;
    }

    public static Map<String, Object> meta(String code, UUID hostId, String deckTitle, long deckQuestionCount,
                                           int questionCount, int secondsPerQuestion, String status,
                                           Integer currentIndex, Long phaseStartedAt, Long phaseEndsAt) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("hostId", hostId.toString());
        m.put("deckTitle", deckTitle);
        m.put("deckQuestionCount", deckQuestionCount);
        m.put("questionCount", questionCount);
        m.put("secondsPerQuestion", secondsPerQuestion);
        m.put("status", status);
        m.put("currentIndex", currentIndex);
        m.put("phaseStartedAt", phaseStartedAt);
        m.put("phaseEndsAt", phaseEndsAt);
        return m;
    }

    static Map<String, Object> meta(LiveGame g) {
        return meta(g.code, g.hostId, g.deckTitle, g.deckQuestionCount, g.questions.size(), g.secondsPerQuestion,
                g.phase.rtdbStatus, g.currentIndex, g.phaseStartedAt, g.phaseEndsAt);
    }

    /** The whole player node. `connected` is client-owned after creation; the server only sets it initially. */
    public static Map<String, Object> player(LivePlayer p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.name);
        m.put("initials", p.initials);
        m.put("seat", p.seat);
        m.put("isHost", p.host);
        m.put("score", p.score);
        m.put("correctCount", p.correctCount);
        m.put("streak", p.streak);
        m.put("answeredCurrent", p.answeredCurrent);
        m.put("lastCorrect", p.lastCorrect);
        m.put("lastPoints", p.lastPoints);
        m.put("lastAnswerMs", p.lastAnswerMs);
        m.put("fastestCorrect", p.fastestCorrect);
        m.put("rank", p.rank);
        m.put("connected", p.connected);
        m.put("left", p.left);
        return m;
    }

    /** questions/{index}: never includes the correct answer. */
    static Map<String, Object> question(LiveQuestion q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", q.text());
        m.put("options", List.copyOf(q.options()));
        m.put("difficulty", q.difficulty());
        return m;
    }
}
