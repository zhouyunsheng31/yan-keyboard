package com.yan.keyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Offline 9-key Wubi 86 decoding engine.
 *
 * Every Han character has a fixed 4-digit code: the Wubi 86 full code letters
 * are mapped to phone digits (2=abc, 3=def, 4=ghi, 5=jkl, 6=mno, 7=pqrs,
 * 8=tuv, 9=wxyz); 3-letter full codes get a trailing "1" pad digit.
 *
 * Input is parsed in blocks of 4 digits. Each complete block looks up its
 * frequency-sorted character candidates; a trailing partial block (< 4 digits)
 * is "pending" and is shown verbatim until completed. Local sentence candidates
 * are produced with a tiny beam search over the blocks (used by "换读").
 */
public class WubiEngine {
    public static final int CODE_LEN = 4;
    /** 12 characters per composing buffer. */
    public static final int MAX_BLOCKS = 12;
    public static final int MAX_DIGITS = MAX_BLOCKS * CODE_LEN;
    /** Max local whole-sentence readings returned by decode() for 换读. */
    public static final int MAX_CANDIDATES = 20;
    /** Max dictionary characters kept per 4-digit code. */
    public static final int MAX_PER_CODE = 20;
    public static final int BEAM = 24;
    public static final int EXPAND_PER_BLOCK = 5;
    public static final char UNKNOWN_CHAR = '□';

    private static final String[] DIGIT_LETTERS = {
            "", "", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"
    };

    public static final class CharCand {
        public final String ch;
        public final long freq;

        public CharCand(String ch, long freq) {
            this.ch = ch;
            this.freq = freq;
        }

        @Override
        public String toString() {
            return ch;
        }
    }

    public static final class Block {
        /** 4 digits for a complete block, or 1-3 digits for a pending tail. */
        public final String digits;
        public final boolean complete;
        /** Frequency-sorted real characters; empty for pending or unknown codes. */
        public final List<CharCand> candidates;

        Block(String digits, boolean complete, List<CharCand> candidates) {
            this.digits = digits;
            this.complete = complete;
            this.candidates = candidates;
        }
    }

    public static final class Candidate {
        public final String text;
        public final double score;
        public final boolean corrected;
        final double baseScore;
        final double memoryBonus;

        public Candidate(String text, double score) {
            this(text, score, false);
        }

        Candidate(String text, double baseScore, boolean corrected) {
            this(text, baseScore, 0, corrected);
        }

        Candidate(String text, double baseScore, double memoryBonus, boolean corrected) {
            this.text = text;
            this.baseScore = baseScore;
            this.memoryBonus = memoryBonus;
            this.score = baseScore + memoryBonus;
            this.corrected = corrected;
        }

        @Override
        public String toString() {
            return text + "(" + String.format(java.util.Locale.US, "%.2f", score) + ")";
        }
    }

    private static final class Entry {
        final String ch;
        final long freq;

        Entry(String ch, long freq) {
            this.ch = ch;
            this.freq = freq;
        }
    }

    private static final class State {
        final String text;
        final double base;
        final double bonus;

        State(String text, double base, double bonus) {
            this.text = text;
            this.base = base;
            this.bonus = bonus;
        }

        double score() { return base + bonus; }
    }

    private static final int FEW_STRICT = 5;
    private static final int CORRECTION_LIMIT = 8;
    private static final int EDIT_CHAR_LIMIT = 32;

    private Map<String, Entry[]> index = Collections.emptyMap();
    private boolean loaded = false;

    /** Phone digit for a Wubi letter, or 0 if not a-y. 'z' is not used in codes. */
    public static char digitForLetter(char c) {
        char l = Character.toLowerCase(c);
        if (l >= 'a' && l <= 'c') return '2';
        if (l >= 'd' && l <= 'f') return '3';
        if (l >= 'g' && l <= 'i') return '4';
        if (l >= 'j' && l <= 'l') return '5';
        if (l >= 'm' && l <= 'o') return '6';
        if (l >= 'p' && l <= 's') return '7';
        if (l >= 't' && l <= 'v') return '8';
        if (l >= 'w' && l <= 'z') return '9';
        return 0;
    }

    /** Letters shown on a digit key ("2" -> "abc"); empty for 0/1. */
    public static String lettersForDigit(char digit) {
        if (digit >= '0' && digit <= '9') return DIGIT_LETTERS[digit - '0'];
        return "";
    }

    /**
     * Maps a Wubi letter code to its 4 phone digits. 3-letter codes get a
     * trailing '1' pad; longer codes are truncated to 4 letters. Returns ""
     * when the code contains a non a-z letter.
     */
    public static String digitsForCode(String code) {
        if (code == null || code.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < code.length() && i < CODE_LEN; i++) {
            char d = digitForLetter(code.charAt(i));
            if (d == 0) return "";
            sb.append(d);
        }
        while (sb.length() < CODE_LEN) sb.append('1');
        return sb.toString();
    }

    /** Keeps only digits 1-9 (the only digits the Chinese layer can produce). */
    public static String normalizeDigits(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '1' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    public boolean isLoaded() {
        return loaded;
    }

    public int getLoadedCharCount() {
        int n = 0;
        for (Entry[] arr : index.values()) n += arr.length;
        return n;
    }

    public void loadGzip(InputStream in) throws IOException {
        try (GZIPInputStream gz = new GZIPInputStream(in);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(gz, StandardCharsets.UTF_8), 1 << 16)) {
            loadReader(reader);
        }
    }

    public void loadTsv(InputStream in) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)) {
            loadReader(reader);
        }
    }

    public void loadReader(BufferedReader reader) throws IOException {
        Map<String, List<Entry>> tmp = new HashMap<>(1 << 12);
        String line;
        boolean first = true;
        while ((line = reader.readLine()) != null) {
            if (first && line.startsWith("\uFEFF")) line = line.substring(1);
            first = false;
            addLine(tmp, line);
        }
        buildIndex(tmp);
    }

    /** Convenience for unit tests: load from a list of "char\tcode\tfreq" lines. */
    public void loadLines(Iterable<String> lines) {
        Map<String, List<Entry>> tmp = new HashMap<>();
        for (String line : lines) {
            addLine(tmp, line);
        }
        buildIndex(tmp);
    }

    private void addLine(Map<String, List<Entry>> tmp, String line) {
        if (line == null) return;
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) return;
        String[] parts = line.split("\t");
        if (parts.length < 2) return;
        String text = parts[0].trim();
        if (text.length() != 1) return; // header or malformed row
        String code = normalizeDigits(parts[1].trim());
        if (code.length() != CODE_LEN) return;
        long freq = 0;
        if (parts.length >= 3) {
            try {
                freq = (long) Double.parseDouble(parts[2].trim());
            } catch (NumberFormatException e) {
                freq = 0;
            }
        }
        if (freq < 0) freq = 0;
        List<Entry> list = tmp.get(code);
        if (list == null) {
            list = new ArrayList<>(4);
            tmp.put(code, list);
        }
        list.add(new Entry(text, freq));
    }

    private void buildIndex(Map<String, List<Entry>> tmp) {
        Map<String, Entry[]> idx = new HashMap<>(Math.max(16, (int) (tmp.size() / 0.75f) + 1));
        for (Map.Entry<String, List<Entry>> me : tmp.entrySet()) {
            List<Entry> list = me.getValue();
            Collections.sort(list, new Comparator<Entry>() {
                @Override
                public int compare(Entry a, Entry b) {
                    int c = Long.compare(b.freq, a.freq);
                    if (c != 0) return c;
                    return a.ch.compareTo(b.ch);
                }
            });
            int n = Math.min(list.size(), MAX_PER_CODE);
            Entry[] arr = new Entry[n];
            for (int i = 0; i < n; i++) arr[i] = list.get(i);
            idx.put(me.getKey(), arr);
        }
        this.index = idx;
        this.loaded = true;
    }

    /**
     * Splits a raw buffer into blocks of 4 digits. The last block is pending
     * (complete=false) when fewer than 4 digits remain.
     */
    public List<Block> blocks(String rawDigits) {
        if (!loaded) return Collections.emptyList();
        String digits = normalizeDigits(rawDigits);
        if (digits.length() > MAX_DIGITS) digits = digits.substring(0, MAX_DIGITS);
        if (digits.isEmpty()) return Collections.emptyList();
        List<Block> out = new ArrayList<>((digits.length() + 3) / 4);
        for (int i = 0; i < digits.length(); i += CODE_LEN) {
            int end = Math.min(i + CODE_LEN, digits.length());
            String part = digits.substring(i, end);
            if (part.length() < CODE_LEN) {
                out.add(new Block(part, false, Collections.<CharCand>emptyList()));
                continue;
            }
            Entry[] es = index.get(part);
            if (es == null || es.length == 0) {
                out.add(new Block(part, true, Collections.<CharCand>emptyList()));
                continue;
            }
            List<CharCand> list = new ArrayList<>(es.length);
            for (Entry e : es) list.add(new CharCand(e.ch, e.freq));
            out.add(new Block(part, true, Collections.unmodifiableList(list)));
        }
        return out;
    }

    public List<Candidate> decode(String rawDigits) {
        return decode(rawDigits, PersonalMemory.EMPTY, false);
    }

    /** One edit at most. Manual expansion never removes a strict candidate. */
    List<Candidate> decode(String rawDigits, PersonalMemory memory, boolean manual) {
        return decodeBlocks(rawDigits, blocks(rawDigits), memory, manual, false);
    }

    /** The merged pool always needs the one-edit lane, even for ambiguous strict codes. */
    List<Candidate> decodeWithCorrections(String digits, List<Block> blocks,
                                          PersonalMemory memory, boolean manual) {
        return decodeBlocks(digits, blocks, memory, manual, true);
    }

    private List<Candidate> decodeBlocks(String rawDigits, List<Block> blocks, PersonalMemory memory,
                                         boolean manual, boolean alwaysCorrect) {
        if (blocks.isEmpty()) return Collections.emptyList();
        Block last = blocks.get(blocks.size() - 1);
        int count = blocks.size() - (last.complete ? 0 : 1);
        String tail = last.complete ? "" : last.digits;
        int misses = 0;
        List<State> strict = initial();
        for (int i = 0; i < count; i++) {
            Block b = blocks.get(i);
            if (b.candidates.isEmpty()) misses++;
            strict = extend(strict, b.candidates, memory, i + 1 == count, true);
        }
        prune(strict, MAX_CANDIDATES);
        Map<String, Candidate> out = new LinkedHashMap<>();
        if (misses == 0) append(out, strict, tail, false, MAX_CANDIDATES);

        if ((alwaysCorrect || manual || out.size() < FEW_STRICT) && count > 0 && misses <= 1) {
            List<State> unchanged = initial();
            List<State> changed = Collections.emptyList();
            for (int i = 0; i < count; i++) {
                Block b = blocks.get(i);
                boolean lastChar = i + 1 == count;
                List<State> next = extend(changed, b.candidates, memory, lastChar, false);
                next.addAll(extendEdits(unchanged, b.digits, memory, lastChar));
                prune(next, BEAM);
                changed = next;
                unchanged = extend(unchanged, b.candidates, memory, lastChar, false);
            }
            append(out, changed, tail, true, out.size() + CORRECTION_LIMIT);
        }
        if (misses > 0 && out.isEmpty()) append(out, strict, tail, false, MAX_CANDIDATES);

        // A 3- or 5-press sequence also looks like an ordinary unfinished input.
        // Only test those shifted boundaries on explicit 换读 / editing, and after
        // the user's current reading. All other blocks must still match strictly.
        if (manual && (tail.length() == 3 || tail.length() == 1)) {
            String raw = normalizeDigits(rawDigits);
            String digits = raw.substring(0, Math.min(raw.length(), MAX_DIGITS));
            int size = tail.length() == 3 ? 3 : 5;
            List<State> resegmented = new ArrayList<>();
            for (int pos = 0; pos + size <= digits.length(); pos += CODE_LEN) {
                resegmented.addAll(decodeShifted(digits, pos, size, memory));
            }
            prune(resegmented, BEAM);
            append(out, resegmented, "", true, out.size() + CORRECTION_LIMIT);
        }
        return new ArrayList<>(out.values());
    }

    private static void append(Map<String, Candidate> out, List<State> states,
                               String tail, boolean corrected, int limit) {
        for (State st : states) {
            if (out.size() >= limit) break;
            String value = st.text + tail;
            out.putIfAbsent(value, new Candidate(value, st.base, st.bonus, corrected));
        }
    }

    private static List<State> initial() {
        return Collections.singletonList(new State("", 0, 0));
    }

    private static State advance(State current, String ch, double weight,
                                 PersonalMemory memory, boolean last) {
        String text = current.text + ch;
        return new State(text, current.base + weight,
                Math.max(current.bonus, memory.bonus(text, last)));
    }

    private static List<State> extend(List<State> states, List<CharCand> options,
                                      PersonalMemory memory, boolean last, boolean allowUnknown) {
        List<State> next = new ArrayList<>();
        int width = Math.min(options.size(), memory.isEmpty() ? EXPAND_PER_BLOCK : MAX_PER_CODE);
        for (State state : states) {
            if (width == 0 && allowUnknown) {
                next.add(advance(state, String.valueOf(UNKNOWN_CHAR), 0, memory, last));
            }
            for (int i = 0; i < width; i++) {
                CharCand c = options.get(i);
                next.add(advance(state, c.ch, Math.log1p(c.freq), memory, last));
            }
        }
        prune(next, BEAM);
        return next;
    }

    private List<State> extendEdits(List<State> states, String observed,
                                    PersonalMemory memory, boolean last) {
        List<State> out = new ArrayList<>();
        if (states.isEmpty()) return out;
        Map<String, Double> chars = new HashMap<>();
        for (Map.Entry<String, Double> variant : SlipModel.reverse(observed).entrySet()) {
            Entry[] entries = index.get(variant.getKey());
            if (entries == null) continue;
            for (Entry e : entries) {
                double weight = Math.log1p(e.freq) - variant.getValue();
                chars.merge(e.ch, weight, Math::max);
            }
        }
        List<Map.Entry<String, Double>> ranked = new ArrayList<>(chars.entrySet());
        ranked.sort(Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue)
                .reversed().thenComparing(Map.Entry::getKey));
        for (int i = 0; i < Math.min(EDIT_CHAR_LIMIT, ranked.size()); i++) {
            Map.Entry<String, Double> entry = ranked.get(i);
            for (State state : states) {
                out.add(advance(state, entry.getKey(), entry.getValue(), memory, last));
            }
        }
        prune(out, BEAM);
        return out;
    }

    private List<State> decodeShifted(String digits, int pos, int size, PersonalMemory memory) {
        List<State> beam = initial();
        for (int i = 0; i < digits.length(); ) {
            int end = i + (i == pos ? size : CODE_LEN);
            String code = digits.substring(i, end);
            if (i == pos) {
                beam = extendEdits(beam, code, memory, end == digits.length());
            } else {
                Entry[] entries = index.get(code);
                if (entries == null) return Collections.emptyList();
                List<CharCand> options = new ArrayList<>(entries.length);
                for (Entry entry : entries) options.add(new CharCand(entry.ch, entry.freq));
                beam = extend(beam, options, memory, end == digits.length(), false);
            }
            if (beam.isEmpty()) break;
            i = end;
        }
        return beam;
    }

    private static void prune(List<State> list, int limit) {
        if (list.size() <= 1) return;
        list.sort(Comparator.comparingDouble(State::score).reversed().thenComparing(st -> st.text));
        java.util.Set<String> seen = new java.util.HashSet<>();
        int kept = 0;
        for (int i = 0; i < list.size() && kept < limit; i++) {
            State st = list.get(i);
            if (seen.add(st.text)) list.set(kept++, st);
        }
        list.subList(kept, list.size()).clear();
    }
}
