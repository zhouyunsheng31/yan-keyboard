package com.yan.keyboard;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, Han-only memory of confirmed compositions, never editor context. */
final class PersonalMemory {
    static final int LIMIT = 768;
    private static final int MAX_COUNT = 255;
    private static final int FRAGMENT_LIMIT = 6;
    static final PersonalMemory EMPTY = new PersonalMemory();

    // On overflow discard least-recently-confirmed entries. JSON preserves insertion order.
    private final LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();

    static boolean isHanText(String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            if (!ModelPrompt.isHan(text.charAt(i))) return false;
        }
        return true;
    }

    boolean isEmpty() { return counts.isEmpty(); }

    boolean learn(String text) {
        if (text == null || text.length() < 2 || text.length() > WubiEngine.MAX_BLOCKS
                || !isHanText(text)) return false;
        // Count a repeated fragment only once per commit, and keep the whole sentence too.
        java.util.Set<String> fragments = new java.util.LinkedHashSet<>();
        for (int i = 0; i + 2 <= text.length(); i++) {
            for (int end = i + 2; end <= Math.min(text.length(), i + FRAGMENT_LIMIT); end++) {
                fragments.add(text.substring(i, end));
            }
        }
        fragments.add(text);
        for (String fragment : fragments) {
            Integer old = counts.remove(fragment);
            put(fragment, old == null ? 1 : Math.min(MAX_COUNT, old + 1));
        }
        return true;
    }

    private void put(String text, int count) {
        counts.put(text, count);
        if (counts.size() > LIMIT) counts.remove(counts.keySet().iterator().next());
    }

    /** Capped longest-suffix preference; overlapping fragments don't accumulate on every key. */
    double bonus(String text, boolean fullSentence) {
        if (counts.isEmpty()) return 0;
        double best = 0;
        for (int len = 2; len <= Math.min(text.length(), FRAGMENT_LIMIT); len++) {
            best = Math.max(best, bonusFor(text.substring(text.length() - len)));
        }
        if (fullSentence && text.length() > FRAGMENT_LIMIT) {
            best = Math.max(best, bonusFor(text));
        }
        return best;
    }

    private double bonusFor(String phrase) {
        Integer count = counts.get(phrase);
        // Confirmed phrase bonus, capped so one repeated phrase cannot dominate every beam.
        return count == null ? 0 : Math.min(14, 4.0 + 2.0 * phrase.length() + Math.log1p(count));
    }

    Map<String, Integer> counts() { return Collections.unmodifiableMap(counts); }

    String encode() {
        StringBuilder out = new StringBuilder("{");
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (out.length() > 1) out.append(',');
            out.append(Json.quote(entry.getKey())).append(':').append(entry.getValue());
        }
        return out.append('}').toString();
    }

    static PersonalMemory decode(String data) {
        PersonalMemory out = new PersonalMemory();
        if (data == null || data.length() > 32_768) return out;
        try {
            for (Map.Entry<String, Object> entry : Json.parseObject(data).entrySet()) {
                String text = entry.getKey();
                Object count = entry.getValue();
                if (text.length() < 2 || text.length() > WubiEngine.MAX_BLOCKS
                        || !isHanText(text) || !(count instanceof Number)) continue;
                int n = ((Number) count).intValue();
                if (n > 0) out.put(text, Math.min(MAX_COUNT, n));
            }
        } catch (IllegalArgumentException ignored) {
            // A corrupt local preference starts with an empty memory.
        }
        return out;
    }
}
