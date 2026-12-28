package com.learn.backend.battle;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The order a battle shows a question's options in. Older decks were generated before the parser balanced the
 * correct answer's position, so the stored order often gives it away; battles shuffle instead.
 *
 * <ul>
 *   <li>Shuffled once per battle question, seeded from the battle id and question index: everyone in the battle
 *       sees the same order, and recomputing it (restart, rejoin, snapshot) gives the same order again.
 *       {@link Random} is used because its algorithm is fixed by the Java spec, so a seed means the same order on
 *       every JVM.</li>
 *   <li>Kept in the stored order when any option refers to the others' positions or contents: "all of the above",
 *       "none of the above", "both ... and ...", "... and ... only" (case-insensitive).</li>
 *   <li>Sorted ascending when every option is a number (e.g. "2", "4", "8", "16").</li>
 * </ul>
 * Only the order changes, never the text, so marking (option equals correctAnswer) is unaffected.
 */
public final class OptionOrder {

    private static final Pattern ORDER_DEPENDENT = Pattern.compile(
            "\\b(all|none) of the above\\b"
                    + "|^\\s*both\\b.+\\band\\b"
                    + "|\\band\\b.+\\bonly\\W*$",
            Pattern.CASE_INSENSITIVE);

    /** An integer or decimal, optional sign, optional thousands commas, optional trailing %. */
    private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?%?|[-+]?\\.\\d+%?");

    private OptionOrder() {
    }

    public static List<String> forBattle(UUID battleId, int questionIndex, List<String> options) {
        if (options.size() < 2 || options.stream().anyMatch(o -> o == null || ORDER_DEPENDENT.matcher(o).find())) {
            return List.copyOf(options);
        }
        if (options.stream().allMatch(o -> NUMBER.matcher(o.trim()).matches())) {
            List<String> sorted = new ArrayList<>(options);
            sorted.sort(Comparator.comparing(OptionOrder::numericValue)); // stable: equal values keep their order
            return List.copyOf(sorted);
        }
        List<String> shuffled = new ArrayList<>(options);
        Collections.shuffle(shuffled, new Random(seed(battleId, questionIndex)));
        return List.copyOf(shuffled);
    }

    static long seed(UUID battleId, int questionIndex) {
        long h = battleId.getMostSignificantBits() * 0x9E3779B97F4A7C15L ^ battleId.getLeastSignificantBits();
        return h * 31 + questionIndex;
    }

    private static BigDecimal numericValue(String option) {
        return new BigDecimal(option.trim().replace(",", "").replace("%", ""));
    }
}
