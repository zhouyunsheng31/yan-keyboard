package com.yan.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class V03ComponentsTest {

    @Test
    public void slipNeighborSubstitutionReversesOrthogonalKey() {
        // On the 1-9 grid, 9 is adjacent to 6 and 8.
        Map<String, Double> variants = SlipModel.reverse("9748");
        assertTrue(variants.containsKey("9749"));
        assertTrue(variants.containsKey("9745"));
        assertTrue(variants.containsKey("9747"));
        assertFalse(variants.containsKey("9748"));
        assertFalse(variants.containsKey("9719")); // diagonal is not a neighbor
        assertEquals(SlipModel.NEIGHBOR, variants.get("9749"), 0.0001);

        // 5 (center) has four orthogonal neighbors; each 1 also has two.
        Map<String, Double> center = SlipModel.reverse("1115");
        assertTrue(center.containsKey("1112"));
        assertTrue(center.containsKey("1114"));
        assertTrue(center.containsKey("1116"));
        assertTrue(center.containsKey("1118"));
        assertTrue(center.containsKey("2115"));
        assertEquals(10, center.size()); // 3 x 2 neighbors of '1' + 4 neighbors of '5' 
    }

    @Test
    public void slipMissingAndRepeatKeys() {
        Map<String, Double> missing = SlipModel.reverse("974");
        assertEquals(33, missing.size()); // 3 positions x 9 digits, adjacent duplicates merged
        assertTrue(missing.containsKey("9749"));
        assertTrue(missing.containsKey("9741"));
        assertEquals(SlipModel.MISSING, missing.get("9749"), 0.0001);
        assertFalse(missing.containsKey("974")); // not 4 digits

        Map<String, Double> repeat = SlipModel.reverse("99749");
        assertEquals(1, repeat.size());
        assertTrue(repeat.containsKey("9749"));
        assertEquals(SlipModel.REPEAT, repeat.get("9749"), 0.0001);
        assertTrue(SlipModel.reverse("98765").isEmpty());
        assertTrue(SlipModel.reverse("12").isEmpty());
        assertTrue(SlipModel.reverse("").isEmpty());
    }

    @Test
    public void correctionCandidatesDoNotDisplaceStrictCandidates() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList(
                "尼\t9748\t500000",
                "你\t9749\t900000",
                "好\t8241\t500000",
                "号\t8241\t400000"
        ));
        // Strict reading exists for 9748 (尼); 9749 (你) is one key away.
        List<WubiEngine.Candidate> local = e.decode("9748");
        assertEquals("尼", local.get(0).text);
        assertFalse(local.get(0).corrected);
        assertTrue(has(local, "你", true));
        // Adding the correction must not push the strict top reading down.
        for (int i = 0; i < local.size(); i++) {
            if ("尼".equals(local.get(i).text)) {
                assertEquals(0, i);
                break;
            }
        }
        // Pending tail is carried by both channels.
        List<WubiEngine.Candidate> withTail = e.decode("97483");
        for (WubiEngine.Candidate c : withTail) assertTrue(c.text.endsWith("3"));
        assertEquals("尼3", withTail.get(0).text);
        assertTrue(has(withTail, "你3", true));
    }

    @Test
    public void correctionOnlyRunsOnManualWhenStrictPoolIsRich() {
        WubiEngine e = new WubiEngine();
        java.util.List<String> rows = new java.util.ArrayList<>();
        rows.add("你\t9749\t900000");
        for (int i = 0; i < 8; i++) {
            rows.add(((char) ('甲' + i)) + "\t9748\t" + (800 - i));
        }
        e.loadLines(rows);
        // 9748 has 8 strict characters (> FEW_STRICT), so non-manual decode stays strict-only.
        List<WubiEngine.Candidate> auto = e.decode("9748", PersonalMemory.EMPTY, false);
        assertEquals(WubiEngine.EXPAND_PER_BLOCK, auto.size()); // strict channel kept intact
        for (WubiEngine.Candidate c : auto) assertFalse(c.corrected);
        // Manual 换读 adds the neighbor correction after the strict channel.
        List<WubiEngine.Candidate> manual = e.decode("9748", PersonalMemory.EMPTY, true);
        assertEquals("你", manual.get(manual.size() - 1).text);
        assertTrue(manual.get(manual.size() - 1).corrected);
        assertFalse(manual.get(0).corrected);
    }

    @Test
    public void missingKeyCorrectionRecoversTargetCharacter() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList("你\t9749\t900000", "尼\t9749\t5000", "好\t8241\t500000"));
        // Missing the final press: 3 digits only, looks like a pending tail.
        List<WubiEngine.Candidate> pending = e.decode("974");
        assertEquals("974", pending.get(0).text); // plain pending digits first
        // Manual 换读 re-segments the three keys as a dropped-press 4-digit code.
        List<WubiEngine.Candidate> manual = e.decode("974", PersonalMemory.EMPTY, true);
        assertTrue(has(manual, "你", true));
        assertTrue(has(manual, "尼", true));
        // Repeat slip: 99749 -> 9749.
        List<WubiEngine.Candidate> repeated = e.decode("99749", PersonalMemory.EMPTY, true);
        assertTrue(has(repeated, "你", true));
    }

    @Test
    public void personalMemoryLearnsFragmentsAndBoosts() {
        PersonalMemory memory = new PersonalMemory();
        assertTrue(memory.isEmpty());
        assertFalse(memory.learn(""));
        assertFalse(memory.learn("你"));
        assertFalse(memory.learn("你好OK"));
        assertFalse(memory.learn(null));
        assertTrue(memory.learn("你好世界"));
        assertFalse(memory.isEmpty());
        // Whole sentence and fragments are stored once per commit.
        Map<String, Integer> counts = memory.counts();
        assertEquals(Integer.valueOf(1), counts.get("你好世界"));
        assertEquals(Integer.valueOf(1), counts.get("你好"));
        assertEquals(Integer.valueOf(1), counts.get("好世"));
        assertEquals(Integer.valueOf(1), counts.get("世界"));
        assertEquals(6, counts.size()); // 4 bigrams + 1 trigram + whole sentence
        assertTrue(memory.learn("你好世界"));
        assertEquals(Integer.valueOf(2), memory.counts().get("你好世界"));
        assertEquals(Integer.valueOf(2), memory.counts().get("你好"));
        // Bonus grows with confirmed count and phrase length, capped at 14.
        double before = memory.bonus("你好世界", true);
        assertTrue(before > 0);
        for (int i = 0; i < 300; i++) memory.learn("你好世界");
        double after = memory.bonus("你好世界", true);
        assertTrue(after >= before);
        assertTrue(after <= 14.0);
        assertEquals(Integer.valueOf(255), memory.counts().get("你好世界"));
        // Capped longest-suffix preference; unrelated text gets no bonus.
        assertEquals(0.0, memory.bonus("天气", true), 0.0001);
        assertTrue(memory.bonus("今天你好世界", true) >= before);
        assertTrue(memory.bonus("今天世界", false) > 0);
        assertTrue(memory.bonus("今天世界", true) == memory.bonus("今天世界", false));
    }

    @Test
    public void personalMemoryHonoursLimitAndRoundTrips() {
        assertEquals(0, PersonalMemory.decode(null).counts().size());
        assertEquals(0, PersonalMemory.decode("not json").counts().size());
        PersonalMemory m = new PersonalMemory();
        for (int i = 0; i < 200; i++) {
            String word = "字" + (char) ('一' + i % 10) + (char) ('甲' + i / 10);
            m.learn(word);
        }
        assertTrue(m.counts().size() <= PersonalMemory.LIMIT);
        String encoded = m.encode();
        PersonalMemory decoded = PersonalMemory.decode(encoded);
        assertEquals(m.counts(), decoded.counts());
        // Corrupt / non-Han / too-short / non-positive entries are ignored.
        PersonalMemory bad = PersonalMemory.decode("{\"你好\":2,\"abc\":3,\"好\":0,\"世界\":-1,\"你\":2}");
        assertEquals(1, bad.counts().size());
        assertEquals(Integer.valueOf(2), bad.counts().get("你好"));
        assertEquals(0, PersonalMemory.EMPTY.counts().size());
        assertFalse(PersonalMemory.isHanText(""));
        assertFalse(PersonalMemory.isHanText("你a"));
        assertTrue(PersonalMemory.isHanText("你好"));
    }

    @Test
    public void personalMemoryInfluencesLocalSentenceRanking() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList(
                "你\t9749\t5000",
                "尼\t9749\t200",
                "好\t8241\t3000",
                "号\t8241\t2000"
        ));
        // Without memory: 你好 is top1.
        assertEquals("你好", e.decode("97498241").get(0).text);
        // A remembered alternative "尼号" outranks the higher-frequency strict top1.
        PersonalMemory memory = new PersonalMemory();
        memory.learn("尼号");
        List<WubiEngine.Candidate> boosted = e.decode("97498241", memory, false);
        assertEquals("尼号", boosted.get(0).text);
        // Every strict combination is still offered.
        assertTrue(has(boosted, "你好", false));
        assertTrue(has(boosted, "你号", false));
        assertTrue(has(boosted, "尼好", false));
        // Unloaded memory path remains unchanged.
        assertEquals("你好", e.decode("97498241", PersonalMemory.EMPTY, false).get(0).text);
    }

    @Test
    public void editorContextRedactsAndKeepsOnlyHanReference() {
        assertEquals("", EditorContext.redact(null));
        assertEquals("", EditorContext.redact(""));
        assertEquals("", EditorContext.redact("abc 123 https://example.com"));
        String redacted = EditorContext.redact("你好abc世界！test@example.com 再见");
        assertTrue(redacted.contains("你好"));
        assertTrue(redacted.contains("世界"));
        assertTrue(redacted.contains("再见"));
        assertTrue(redacted.contains("!")); // NFKC folds full-width punctuation
        assertFalse(redacted.contains("abc"));
        assertFalse(redacted.contains("example"));
        assertFalse(redacted.contains("123"));
        assertFalse(redacted.toLowerCase().contains("http"));
        // NFKC folds full-width Latin into redacted runs.
        String folded = EditorContext.redact("中文ＡＢＣ测试");
        assertFalse(folded.contains("Ａ"));
        assertFalse(folded.contains("A"));
        // Only the last WINDOW characters are considered.
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 200; i++) longText.append('汉');
        String tail = EditorContext.redact(longText);
        assertEquals(EditorContext.WINDOW, tail.length());
        assertEquals(0, EditorContext.prefix("").length());
        assertTrue(EditorContext.prefix("你好").contains("「你好」"));
        // Punctuation and spaces are kept between Han runs.
        assertEquals("你 好,世界", EditorContext.redact("你 好，世界"));
    }

    private static boolean has(List<WubiEngine.Candidate> list, String text, boolean corrected) {
        for (WubiEngine.Candidate c : list) {
            if (text.equals(c.text) && c.corrected == corrected) return true;
        }
        return false;
    }
}
