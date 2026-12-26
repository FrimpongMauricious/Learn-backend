package com.learn.backend.battle;

import com.learn.backend.entity.Question;
import com.learn.backend.enums.Difficulty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Picks battle questions at random with a balanced mix of difficulties: it takes one EASY, one MEDIUM, one HARD,
 * and so on round-robin, skipping a difficulty once it runs out, then shuffles the final order.
 */
@Component
public class QuestionPicker {

    private final Random random;

    @Autowired
    public QuestionPicker() {
        this(new SecureRandom());
    }

    public QuestionPicker(Random random) {
        this.random = random;
    }

    /** Returns min(count, pool size) distinct questions. */
    public List<Question> pick(List<Question> pool, int count) {
        Map<Difficulty, Deque<Question>> buckets = new EnumMap<>(Difficulty.class);
        for (Difficulty d : Difficulty.values()) {
            buckets.put(d, new ArrayDeque<>());
        }
        List<Question> shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled, random);
        for (Question q : shuffled) {
            buckets.get(q.getDifficulty() == null ? Difficulty.MEDIUM : q.getDifficulty()).add(q);
        }

        int target = Math.min(count, pool.size());
        List<Question> picked = new ArrayList<>(target);
        while (picked.size() < target) {
            for (Difficulty d : Difficulty.values()) {
                Question q = buckets.get(d).poll();
                if (q != null) {
                    picked.add(q);
                    if (picked.size() == target) {
                        break;
                    }
                }
            }
        }
        Collections.shuffle(picked, random);
        return picked;
    }
}
