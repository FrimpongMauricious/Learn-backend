package com.learn.backend.battle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Standard competition ranking ("1, 1, 3"): higher score first, then lower total answer time.
 * Players with the same score AND the same total answer time share a rank.
 */
public final class Ranking {

    public record Entry<K>(K key, long score, long totalAnswerMs) {
    }

    private Ranking() {
    }

    public static <K> Map<K, Integer> rank(List<Entry<K>> entries) {
        List<Entry<K>> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.<Entry<K>>comparingLong(Entry::score).reversed()
                .thenComparingLong(Entry::totalAnswerMs));

        Map<K, Integer> ranks = new HashMap<>();
        Entry<K> previous = null;
        int previousRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            Entry<K> e = sorted.get(i);
            boolean tied = previous != null
                    && previous.score() == e.score()
                    && previous.totalAnswerMs() == e.totalAnswerMs();
            int rank = tied ? previousRank : i + 1;
            ranks.put(e.key(), rank);
            previous = e;
            previousRank = rank;
        }
        return ranks;
    }
}
