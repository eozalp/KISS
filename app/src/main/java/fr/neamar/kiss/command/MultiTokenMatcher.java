package fr.neamar.kiss.command;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;
import fr.neamar.kiss.utils.fuzzy.MatchInfo;

/**
 * Order-independent multi-word AND fuzzy matcher.
 * Every whitespace-separated token in the query must match at least one searchable field.
 */
public final class MultiTokenMatcher {
    private final List<FuzzyScore> tokenMatchers;

    public MultiTokenMatcher(@NonNull String rawQuery) {
        String[] parts = rawQuery.trim().split("\\s+");
        tokenMatchers = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            StringNormalizer.Result normalized = StringNormalizer.normalizeWithResult(part, false);
            if (normalized.codePoints.length > 0) {
                tokenMatchers.add(new FuzzyScore(normalized.codePoints, false));
            }
        }
    }

    public boolean isEmpty() {
        return tokenMatchers.isEmpty();
    }

    /**
     * Matches all tokens against the given fields (first field gets full weight, secondary fields get a small penalty).
     *
     * @return combined relevance score (> 0) if ALL tokens match, or -1 if any token fails to match.
     */
    public int matchAll(@NonNull StringNormalizer.Result... fields) {
        if (tokenMatchers.isEmpty() || fields.length == 0) {
            return -1;
        }
        int totalScore = 0;
        for (FuzzyScore matcher : tokenMatchers) {
            int bestTokenScore = -1;
            for (int i = 0; i < fields.length; i++) {
                StringNormalizer.Result field = fields[i];
                if (field == null || field.codePoints.length == 0) {
                    continue;
                }
                MatchInfo info = matcher.match(field.codePoints);
                if (info.match) {
                    int penalty = i * 10;
                    int score = Math.max(1, info.score - penalty);
                    if (score > bestTokenScore) {
                        bestTokenScore = score;
                    }
                }
            }
            if (bestTokenScore < 0) {
                return -1;
            }
            totalScore += bestTokenScore;
        }
        return Math.max(1, totalScore / tokenMatchers.size());
    }
}
