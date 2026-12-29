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

        public Candidate(String text, double score) {
            this.text = text;
            this.score = score;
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
        final double score;

        State(String text, double score) {
            this.text = text;
            this.score = score;
        }
    }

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

    /**
     * Decodes the buffer into up to 20 whole-sentence local readings, best
     * first. A pending tail is appended verbatim to every candidate (and when
     * no block is complete yet the single candidate is the pending digits).
     */
    public List<Candidate> decode(String rawDigits) {
        if (!loaded) return Collections.emptyList();
        String digits = normalizeDigits(rawDigits);
        if (digits.isEmpty()) return Collections.emptyList();
        if (digits.length() > MAX_DIGITS) digits = digits.substring(0, MAX_DIGITS);
        List<Block> blocks = blocks(digits);
        if (blocks.isEmpty()) return Collections.emptyList();

        int completeCount = 0;
        String pendingTail = "";
        for (Block b : blocks) {
            if (b.complete) completeCount++;
            else pendingTail = b.digits;
        }
        if (completeCount == 0) {
            return Collections.singletonList(new Candidate(pendingTail, 0.0));
        }

        List<State> beam = new ArrayList<>();
        beam.add(new State("", 0.0));
        for (int bi = 0; bi < completeCount; bi++) {
            Block b = blocks.get(bi);
            List<CharCand> cands = b.candidates;
            List<State> next = new ArrayList<>(beam.size() * EXPAND_PER_BLOCK);
            if (cands.isEmpty()) {
                for (State st : beam) {
                    next.add(new State(st.text + UNKNOWN_CHAR, st.score));
                }
            } else {
                int cnt = Math.min(cands.size(), EXPAND_PER_BLOCK);
                for (State st : beam) {
                    for (int k = 0; k < cnt; k++) {
                        CharCand cc = cands.get(k);
                        double sc = st.score + Math.log(cc.freq + 1.0);
                        next.add(new State(st.text + cc.ch, sc));
                    }
                }
            }
            prune(next, BEAM);
            beam = next;
        }

        List<State> finals = new ArrayList<>(beam);
        prune(finals, MAX_CANDIDATES);
        List<Candidate> out = new ArrayList<>(finals.size());
        for (State st : finals) {
            out.add(new Candidate(st.text + pendingTail, st.score));
        }
        return out;
    }

    private static void prune(List<State> list, int limit) {
        if (list.size() <= 1) return;
        Collections.sort(list, new Comparator<State>() {
            @Override
            public int compare(State a, State b) {
                int c = Double.compare(b.score, a.score);
                if (c != 0) return c;
                return a.text.compareTo(b.text);
            }
        });
        List<State> kept = new ArrayList<>(Math.min(limit, list.size()));
        Map<String, Boolean> seen = new HashMap<>();
        for (State s : list) {
            if (seen.put(s.text, Boolean.TRUE) != null) continue;
            kept.add(s);
            if (kept.size() >= limit) break;
        }
        list.clear();
        list.addAll(kept);
    }
}
