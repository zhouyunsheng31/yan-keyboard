package com.yan.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CandidatePoolTest {
    private static WubiEngine engine() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList("你\t9749\t5000", "尼\t9749\t200", "倪\t9748\t500000",
                "好\t8241\t3000", "号\t8241\t2000"));
        return e;
    }

    @Test
    public void rimeDoesNotBypassWubiMemoryOrCorrectionDuringNormalTyping() {
        WubiEngine e = engine();
        String digits = "974982413";
        List<String> rime = Arrays.asList("你好", "你号");
        List<WubiEngine.Candidate> plain = CandidatePool.build(digits, rime, e, PersonalMemory.EMPTY, false);
        assertEquals("你好3", plain.get(0).text);
        assertEquals("你号3", plain.get(1).text);
        assertTrue(has(plain, "倪好3", true));

        PersonalMemory memory = new PersonalMemory();
        assertTrue(memory.learn("尼号")); // This strict reading was absent from Rime's menu.
        List<WubiEngine.Candidate> merged = CandidatePool.build(digits, rime, e, memory, false);
        assertEquals("尼号3", merged.get(0).text);
        assertFalse(merged.get(0).corrected);
        assertTrue(has(merged, "你好3", false));
        assertTrue(has(merged, "倪好3", true));
        assertTrue(merged.get(merged.size() - 1).corrected);
        assertUniqueAndPartitioned(merged);
    }

    @Test
    public void rememberedRimeDuplicateGetsBoostedOnce() {
        WubiEngine e = engine();
        PersonalMemory memory = new PersonalMemory();
        assertTrue(memory.learn("你号"));
        List<WubiEngine.Candidate> merged = CandidatePool.build("97498241",
                Arrays.asList("你好", "你号", "你号"), e, memory, false);
        assertEquals("你号", merged.get(0).text);
        assertEquals(memory.bonus("你号", true), merged.get(0).memoryBonus, 0.001);
        assertUniqueAndPartitioned(merged);
    }

    @Test
    public void dedupPrefersStrictEvenIfWubiMarksTheSameTextCorrected() {
        WubiEngine e = engine();
        List<WubiEngine.Candidate> merged = CandidatePool.build("97498241",
                Arrays.asList("你好", "你好", "倪好"), e, PersonalMemory.EMPTY, false);
        assertTrue(has(merged, "倪好", false));
        assertFalse(has(merged, "倪好", true));
        assertTrue(has(merged, "倪号", true));
        assertUniqueAndPartitioned(merged);
    }

    @Test
    public void jevGetsTheWholeBoundedPoolEvenWithManyStrictReadings() {
        WubiEngine e = new WubiEngine();
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            rows.add((char) ('一' + i) + "\t9749\t" + (100 - i));
            rows.add((char) ('乙' + i) + "\t8241\t" + (100 - i));
        }
        rows.add("倪\t9748\t500000");
        e.loadLines(rows);
        String digits = "974982419";
        // Five distinct strict readings outside the Java beam (as a phrase dictionary can find).
        List<WubiEngine.Candidate> javaOnly = e.decode(digits);
        List<String> rime = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            for (int j = 0; j < 5; j++) {
                String sentence = "" + (char) ('一' + i) + (char) ('乙' + j);
                if (!has(javaOnly, sentence + "9", false)) rime.add(sentence);
            }
        }
        assertEquals(CandidatePool.RIME_LIMIT, rime.size());
        List<WubiEngine.Candidate> merged = CandidatePool.build(digits, rime, e, PersonalMemory.EMPTY, false);
        assertEquals(rime.get(0) + "9", merged.get(0).text);
        assertUniqueAndPartitioned(merged);
        JevPrompt.Request req = JevPrompt.selection(null, "", e.blocks(digits), merged);
        assertEquals(merged.size(), req.options.size());
        assertTrue(req.options.containsKey("C25"));
        assertTrue(req.options.containsKey("E1"));
        assertTrue(req.resolve("E1").startsWith("倪"));
        assertTrue(req.resolve("E1").endsWith("9"));
        assertTrue(req.body.contains("\"E1\":\"" + req.options.get("E1") + "\""));
    }

    @Test
    public void jevResolvesShiftedCorrectionWithoutReattachingConsumedTail() {
        WubiEngine e = engine();
        String digits = "977498241"; // Repeat the 7 in 9749, then enter 8241.
        List<WubiEngine.Candidate> merged = CandidatePool.build(digits, Collections.emptyList(), e,
                PersonalMemory.EMPTY, true);
        JevPrompt.Request req = JevPrompt.selection(null, "", e.blocks(digits), merged);
        assertTrue(req.body.contains("已重新分段并用完尾键的纠错候选"));
        assertTrue(req.options.keySet().stream().anyMatch(id -> "你好".equals(req.resolve(id))));
    }

    @Test
    public void javaFallbackAndManualResegmentationStillWork() {
        WubiEngine e = engine();
        assertEquals("974", CandidatePool.build("974", Collections.emptyList(), e,
                PersonalMemory.EMPTY, false).get(0).text);
        List<WubiEngine.Candidate> manual = CandidatePool.build("974", Collections.emptyList(), e,
                PersonalMemory.EMPTY, true);
        assertEquals("974", manual.get(0).text);
        assertTrue(has(manual, "你", true));
        assertEquals("好1", CandidatePool.build("82411", Collections.singletonList("好"), null,
                PersonalMemory.EMPTY, false).get(0).text);
    }

    private static boolean has(List<WubiEngine.Candidate> items, String text, boolean corrected) {
        for (WubiEngine.Candidate c : items) {
            if (c.text.equals(text) && c.corrected == corrected) return true;
        }
        return false;
    }

    private static void assertUniqueAndPartitioned(List<WubiEngine.Candidate> items) {
        Set<String> seen = new HashSet<>();
        boolean seenCorrection = false;
        for (WubiEngine.Candidate c : items) {
            assertTrue("duplicate: " + c.text, seen.add(c.text));
            if (seenCorrection) assertTrue("strict candidate after correction: " + c.text, c.corrected);
            seenCorrection |= c.corrected;
        }
    }
}
