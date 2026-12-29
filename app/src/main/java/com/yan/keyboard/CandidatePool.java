package com.yan.keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds the shared local/Jev pool without depending on the Android IME or JNI. */
final class CandidatePool {
    static final int RIME_LIMIT = 5;

    private CandidatePool() {}

    static List<WubiEngine.Candidate> build(String digits, List<String> rimeMenu,
                                            WubiEngine engine, PersonalMemory memory, boolean manual) {
        int length = digits.length() / WubiEngine.CODE_LEN;
        String tail = digits.substring(length * WubiEngine.CODE_LEN);
        List<WubiEngine.Block> blocks = engine == null ? Collections.emptyList() : engine.blocks(digits);
        List<WubiEngine.Candidate> local = blocks.isEmpty() ? Collections.emptyList()
                : engine.decodeWithCorrections(digits, blocks, memory, manual);

        Map<String, WubiEngine.Candidate> strict = new LinkedHashMap<>();
        double ceiling = 0;
        double floor = Double.POSITIVE_INFINITY;
        for (String text : rimeMenu) {
            if (!PersonalMemory.isHanText(text) || text.length() != length || strict.containsKey(text + tail)) {
                continue;
            }
            // Compare both sources on the same log-frequency scale, but never reverse
            // Rime's native order unless confirmed personal memory improves a reading.
            floor = Math.min(floor, baseScore(text, blocks));
            if (strict.isEmpty()) ceiling = floor;
            strict.put(text + tail, new WubiEngine.Candidate(text + tail, floor, memoryBonus(text, memory), false));
            if (strict.size() == RIME_LIMIT) break;
        }
        if (strict.isEmpty()) return local; // Wubi already partitions, dedups and supplies pending/unknown fallback.

        for (WubiEngine.Candidate c : local) {
            if (c.corrected || strict.containsKey(c.text)) continue;
            // A Java placeholder is not a strict reading if Rime decoded the buffer.
            if (!PersonalMemory.isHanText(c.text.substring(0, length))) continue;
            double upper = c.memoryBonus > 0 ? ceiling : floor;
            strict.put(c.text, new WubiEngine.Candidate(c.text, Math.min(c.baseScore, upper), c.memoryBonus, false));
        }
        List<WubiEngine.Candidate> out = new ArrayList<>(strict.values());
        // Stable ties preserve source order, including Rime before unboosted Java paths.
        out.sort(Comparator.comparingDouble((WubiEngine.Candidate c) -> c.score).reversed());
        for (WubiEngine.Candidate c : local) {
            if (c.corrected && !strict.containsKey(c.text)) out.add(c);
        }
        return out;
    }

    private static double baseScore(String text, List<WubiEngine.Block> blocks) {
        double score = 0;
        for (int i = 0; i < Math.min(text.length(), blocks.size()); i++) {
            List<WubiEngine.CharCand> options = blocks.get(i).candidates;
            if (options.isEmpty()) continue;
            // Lookup normally finds the Rime character in the shared lexicon. When
            // it was truncated out of Java's per-code list, use the lowest kept frequency.
            long freq = options.get(options.size() - 1).freq;
            for (WubiEngine.CharCand opt : options) {
                if (opt.ch.charAt(0) == text.charAt(i)) {
                    freq = opt.freq;
                    break;
                }
            }
            score += Math.log1p(freq);
        }
        return score;
    }

    private static double memoryBonus(String text, PersonalMemory memory) {
        if (memory.isEmpty()) return 0;
        double best = 0;
        for (int end = 2; end <= text.length(); end++) {
            best = Math.max(best, memory.bonus(text.substring(0, end), end == text.length()));
        }
        return best;
    }
}
