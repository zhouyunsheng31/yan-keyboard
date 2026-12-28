package com.yan.keyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Offline 9-key (T9) Chinese decoding engine.
 *
 * Maps digits 2-9 to pinyin letters (2=abc ... 9=wxyz), stores a lexicon of
 * (text, digit-pattern, frequency), and decodes a whole digit buffer with a
 * beam-search word segmentation. Candidate 0 is the best whole-sentence
 * reading; the rest are fallbacks (used by the "换读法" key).
 */
public class NineKeyEngine {
    public static final int MAX_DIGITS = 30;
    public static final int MAX_CANDIDATES = 20;
    public static final int MAX_PER_PATTERN = 40;
    private static final int BEAM = 24;
    private static final int TOP_COMPLETE = 8;
    private static final int EXPAND_PER_PATTERN = 5;
    private static final int MAX_PATTERN_LEN = 26;
    private static final int PREFIX_KEY_LAYERS = 6; // precomputed prefixes up to 6 digits
    private static final int PREFIX_ENTRIES = 24;
    private static final double LENGTH_BONUS = 0.2;
    private static final double PREFIX_CHAR_PENALTY = 0.45;
    private static final double PREFIX_BASE_PENALTY = 0.15;

    private static final String[] DIGIT_LETTERS = {
            "", "", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"
    };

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
        final String text;
        final String pattern;
        final long freq;

        Entry(String text, String pattern, long freq) {
            this.text = text;
            this.pattern = pattern;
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
    private Map<String, Entry[]> prefixIndex = Collections.emptyMap();
    private double logTotal = 1.0;
    private boolean loaded = false;

    /** Returns the T9 digit char for a letter, or 0 if not a-z. */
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

    /** Digit string for a toneless pinyin string (used by tests/tools). */
    public static String encodePinyin(String pinyin) {
        if (pinyin == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pinyin.length(); i++) {
            char d = digitForLetter(pinyin.charAt(i));
            if (d != 0) sb.append(d);
        }
        return sb.toString();
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** Load lexicon from a gzip-compressed TSV stream (text \t pattern \t freq). */
    public void loadGzip(InputStream in) throws IOException {
        try (GZIPInputStream gz = new GZIPInputStream(in);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(gz, StandardCharsets.UTF_8), 1 << 16)) {
            loadReader(reader);
        }
    }

    /** Load lexicon from a plain TSV stream. */
    public void loadTsv(InputStream in) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)) {
            loadReader(reader);
        }
    }

    public void loadReader(BufferedReader reader) throws IOException {
        Map<String, List<Entry>> tmp = new HashMap<>(1 << 16);
        String line;
        boolean first = true;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) continue;
            if (first && line.startsWith("\uFEFF")) line = line.substring(1);
            first = false;
            String[] parts = line.split("\t");
            if (parts.length < 2) continue;
            String text = parts[0].trim();
            String pattern = parts[1].trim();
            long freq = 1;
            if (parts.length >= 3) {
                String f = parts[2].trim();
                try {
                    freq = (long) Double.parseDouble(f);
                } catch (NumberFormatException e) {
                    freq = 1;
                }
            }
            if (text.isEmpty() || pattern.isEmpty()) continue;
            if (text.equals("text") && pattern.equals("pattern")) continue; // header
            pattern = normalizeDigits(pattern);
            if (pattern.length() > MAX_PATTERN_LEN) continue;
            if (freq < 0) freq = 0;
            List<Entry> list = tmp.get(pattern);
            if (list == null) {
                list = new ArrayList<>(4);
                tmp.put(pattern, list);
            }
            list.add(new Entry(text, pattern, freq));
        }
        buildIndex(tmp);
    }

    /** Convenience for unit tests: load from a list of "text\tpattern\tfreq" lines. */
    public void loadLines(Iterable<String> lines) {
        Map<String, List<Entry>> tmp = new HashMap<>();
        for (String line : lines) {
            if (line == null || line.isEmpty()) continue;
            String[] parts = line.split("\t");
            if (parts.length < 2) continue;
            String text = parts[0].trim();
            String pattern = normalizeDigits(parts[1].trim());
            long freq = 1;
            if (parts.length >= 3) {
                try {
                    freq = (long) Double.parseDouble(parts[2].trim());
                } catch (NumberFormatException ignored) {
                    freq = 1;
                }
            }
            if (text.isEmpty() || pattern.isEmpty() || pattern.length() > MAX_PATTERN_LEN) continue;
            if (freq < 0) freq = 0;
            List<Entry> list = tmp.get(pattern);
            if (list == null) {
                list = new ArrayList<>(4);
                tmp.put(pattern, list);
            }
            list.add(new Entry(text, pattern, freq));
        }
        buildIndex(tmp);
    }

    private static String normalizeDigits(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    private void buildIndex(Map<String, List<Entry>> tmp) {
        Map<String, Entry[]> idx = new HashMap<>(Math.max(16, (int) (tmp.size() / 0.75f) + 1));
        long total = 0;
        for (Map.Entry<String, List<Entry>> me : tmp.entrySet()) {
            List<Entry> list = me.getValue();
            Collections.sort(list, new Comparator<Entry>() {
                @Override
                public int compare(Entry a, Entry b) {
                    int c = Long.compare(b.freq, a.freq);
                    if (c != 0) return c;
                    return a.text.compareTo(b.text);
                }
            });
            int n = Math.min(list.size(), MAX_PER_PATTERN);
            Entry[] arr = new Entry[n];
            for (int i = 0; i < n; i++) {
                arr[i] = list.get(i);
                total += arr[i].freq + 1;
            }
            idx.put(me.getKey(), arr);
        }
        // Prefix index: for each pattern, register its prefixes (length 1..6) so
        // incomplete pinyin tails can be completed without scanning the dictionary.
        Map<String, List<Entry>> pre = new HashMap<>(Math.max(16, idx.size() * 2));
        for (Map.Entry<String, Entry[]> me : idx.entrySet()) {
            String pat = me.getKey();
            Entry[] arr = me.getValue();
            int maxL = Math.min(PREFIX_KEY_LAYERS, pat.length());
            for (int L = 1; L <= maxL; L++) {
                String p = pat.substring(0, L);
                List<Entry> list = pre.get(p);
                if (list == null) {
                    list = new ArrayList<>(8);
                    pre.put(p, list);
                }
                for (Entry e : arr) {
                    if (!e.text.isEmpty()) list.add(e);
                }
            }
        }
        Map<String, Entry[]> preIdx = new HashMap<>(Math.max(16, (int) (pre.size() / 0.75f) + 1));
        for (Map.Entry<String, List<Entry>> me : pre.entrySet()) {
            List<Entry> list = me.getValue();
            Collections.sort(list, new Comparator<Entry>() {
                @Override
                public int compare(Entry a, Entry b) {
                    int c = Long.compare(b.freq, a.freq);
                    if (c != 0) return c;
                    return a.pattern.length() - b.pattern.length();
                }
            });
            int n = Math.min(list.size(), PREFIX_ENTRIES);
            Entry[] arr = new Entry[n];
            for (int i = 0; i < n; i++) arr[i] = list.get(i);
            preIdx.put(me.getKey(), arr);
        }
        this.index = idx;
        this.prefixIndex = preIdx;
        this.logTotal = Math.log(Math.max(2.0, (double) total));
        this.loaded = true;
    }

    /**
     * Decode a digit buffer into up to 20 candidates, best first.
     * Never throws; returns an empty list when nothing can be decoded.
     */
    public List<Candidate> decode(String rawDigits) {
        if (rawDigits == null || rawDigits.isEmpty() || !loaded) {
            return Collections.emptyList();
        }
        String digits = normalizeDigits(rawDigits);
        if (digits.isEmpty()) return Collections.emptyList();
        if (digits.length() > MAX_DIGITS) digits = digits.substring(0, MAX_DIGITS);
        final int n = digits.length();

        List<List<State>> reach = new ArrayList<>(n + 1);
        for (int i = 0; i <= n; i++) reach.add(new ArrayList<State>());
        reach.get(0).add(new State("", 0.0));

        for (int i = 0; i < n; i++) {
            List<State> cur = reach.get(i);
            if (cur.isEmpty()) continue;
            prune(cur, BEAM);
            int maxL = Math.min(MAX_PATTERN_LEN, n - i);
            for (int si = 0; si < cur.size(); si++) {
                State st = cur.get(si);
                for (int L = 1; L <= maxL; L++) {
                    Entry[] es = index.get(digits.substring(i, i + L));
                    if (es == null) continue;
                    int cnt = Math.min(es.length, EXPAND_PER_PATTERN);
                    for (int k = 0; k < cnt; k++) {
                        Entry e = es[k];
                        double sc = st.score + wordScore(e);
                        reach.get(i + L).add(new State(st.text + e.text, sc));
                    }
                }
            }
        }

        Map<String, Candidate> merged = new HashMap<>();
        // 1. Whole-buffer segmentations (top 8 distinct).
        List<State> complete = reach.get(n);
        prune(complete, TOP_COMPLETE * 3);
        int addedComplete = 0;
        for (State st : complete) {
            if (st.text.isEmpty()) continue;
            double sc = st.score + 0.1; // complete parse bonus
            putBetter(merged, st.text, sc);
            if (++addedComplete >= TOP_COMPLETE) break;
        }

        // 2. Prefix completions: any reachable partial prefix + an entry whose
        //    pattern starts with the remaining digits.
        for (int i = 0; i < n; i++) {
            List<State> states = reach.get(i);
            if (states.isEmpty()) continue;
            prune(states, 4);
            String rem = digits.substring(i);
            Entry[] entries = lookupPrefix(rem);
            if (entries == null || entries.length == 0) continue;
            int maxEntries = Math.min(entries.length, 10);
            for (State st : states) {
                for (int k = 0; k < maxEntries; k++) {
                    Entry e = entries[k];
                    int extra = e.pattern.length() - rem.length();
                    double sc = st.score + wordScore(e)
                            - PREFIX_BASE_PENALTY
                            - PREFIX_CHAR_PENALTY * Math.max(0, extra);
                    putBetter(merged, st.text + e.text, sc);
                }
            }
        }

        if (merged.isEmpty()) return Collections.emptyList();
        List<Candidate> out = new ArrayList<>(merged.values());
        Collections.sort(out, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                int c = Double.compare(b.score, a.score);
                if (c != 0) return c;
                return a.text.compareTo(b.text);
            }
        });
        if (out.size() > MAX_CANDIDATES) {
            out = new ArrayList<>(out.subList(0, MAX_CANDIDATES));
        }
        return out;
    }

    private Entry[] lookupPrefix(String rem) {
        if (rem.length() <= PREFIX_KEY_LAYERS) {
            return prefixIndex.get(rem);
        }
        // Longer partial tails are rare; if the whole remainder is a prefix of a
        // pattern we cannot use the capped map, so fall back to nothing (the DP
        // will still usually produce complete readings char by char).
        return null;
    }

    private double wordScore(Entry e) {
        return Math.log(e.freq + 1.0) - logTotal
                + LENGTH_BONUS * Math.max(0, e.text.length() - 1);
    }

    private static void putBetter(Map<String, Candidate> map, String text, double score) {
        if (text == null || text.isEmpty()) return;
        Candidate old = map.get(text);
        if (old == null || score > old.score) {
            map.put(text, new Candidate(text, score));
        }
    }

    private static void prune(List<State> list, int limit) {
        if (list.size() <= 1) return;
        Collections.sort(list, new Comparator<State>() {
            @Override
            public int compare(State a, State b) {
                return Double.compare(b.score, a.score);
            }
        });
        // Deduplicate equal texts while pruning so the beam keeps diverse readings.
        List<State> kept = new ArrayList<>(Math.min(limit, list.size()));
        HashMap<String, Boolean> seen = new HashMap<>();
        for (State s : list) {
            if (seen.put(s.text, Boolean.TRUE) != null) continue;
            kept.add(s);
            if (kept.size() >= limit) break;
        }
        list.clear();
        list.addAll(kept);
    }
}
