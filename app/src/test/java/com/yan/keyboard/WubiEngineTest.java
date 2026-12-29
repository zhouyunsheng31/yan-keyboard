package com.yan.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class WubiEngineTest {

    private static final List<String> SMALL = Arrays.asList(
            "# code\tfreq",
            "你\t9749\t900000",
            "尼\t9749\t5000",
            "好\t8241\t500000",
            "号\t8241\t400000",
            "中\t5451\t800000",
            "国\t5494\t700000",
            "我\t8768\t1000000"
    );

    private static WubiEngine engine() {
        WubiEngine e = new WubiEngine();
        e.loadLines(SMALL);
        return e;
    }

    @Test
    public void digitMappingCoversAlphabet() {
        assertEquals('2', WubiEngine.digitForLetter('a'));
        assertEquals('2', WubiEngine.digitForLetter('c'));
        assertEquals('3', WubiEngine.digitForLetter('d'));
        assertEquals('4', WubiEngine.digitForLetter('i'));
        assertEquals('5', WubiEngine.digitForLetter('l'));
        assertEquals('6', WubiEngine.digitForLetter('o'));
        assertEquals('7', WubiEngine.digitForLetter('s'));
        assertEquals('8', WubiEngine.digitForLetter('v'));
        assertEquals('9', WubiEngine.digitForLetter('w'));
        assertEquals('9', WubiEngine.digitForLetter('z'));
        assertEquals('2', WubiEngine.digitForLetter('A'));
        assertEquals(0, WubiEngine.digitForLetter('1'));
        assertEquals(0, WubiEngine.digitForLetter('中'));

        assertEquals("abc", WubiEngine.lettersForDigit('2'));
        assertEquals("pqrs", WubiEngine.lettersForDigit('7'));
        assertEquals("wxyz", WubiEngine.lettersForDigit('9'));
        assertEquals("", WubiEngine.lettersForDigit('1'));
    }

    @Test
    public void fourLetterAndPaddedThreeLetterCodes() {
        assertEquals("9749", WubiEngine.digitsForCode("wqiy")); // 你
        assertEquals("8241", WubiEngine.digitsForCode("vbg"));  // 好 (3-code + 1)
        assertEquals("5451", WubiEngine.digitsForCode("khk"));  // 中 (3-code + 1)
        assertEquals("8768", WubiEngine.digitsForCode("trnt")); // 我
        assertEquals("", WubiEngine.digitsForCode(""));
        assertEquals("", WubiEngine.digitsForCode("ab1"));
    }

    @Test
    public void parseFourDigitBlocksAndPendingTail() {
        WubiEngine e = engine();
        // Fewer than 4 digits: pending, shown verbatim.
        assertEquals("9", e.decode("9").get(0).text);
        assertEquals("974", e.decode("974").get(0).text);
        // Complete block.
        assertEquals("你", e.decode("9749").get(0).text);
        // Complete block + pending tail.
        assertEquals("你8", e.decode("97498").get(0).text);
        assertEquals("你82", e.decode("974982").get(0).text);
        // Two complete blocks.
        assertEquals("你好", e.decode("97498241").get(0).text);

        List<WubiEngine.Block> blocks = e.blocks("974982");
        assertEquals(2, blocks.size());
        assertTrue(blocks.get(0).complete);
        assertEquals("9749", blocks.get(0).digits);
        assertEquals("你", blocks.get(0).candidates.get(0).ch);
        assertFalse(blocks.get(1).complete);
        assertEquals("82", blocks.get(1).digits);
        assertTrue(blocks.get(1).candidates.isEmpty());
    }

    @Test
    public void venuesOrderedByFrequencyAndPaddedLookup() {
        WubiEngine e = engine();
        List<WubiEngine.CharCand> cands = e.blocks("9749").get(0).candidates;
        assertEquals(2, cands.size());
        assertEquals("你", cands.get(0).ch);
        assertEquals("尼", cands.get(1).ch);
        assertTrue(cands.get(0).freq > cands.get(1).freq);

        // Padded 3-letter code resolves through the same 4-digit code.
        List<WubiEngine.CharCand> hao = e.blocks("8241").get(0).candidates;
        assertEquals("好", hao.get(0).ch);
        assertEquals("号", hao.get(1).ch);
    }

    @Test
    public void cycleCandidatesContainAlternativeSentences() {
        WubiEngine e = engine();
        List<WubiEngine.Candidate> c = e.decode("97498241");
        assertTrue(c.size() >= 4);
        assertEquals("你好", c.get(0).text);
        // Alternative combinations for 换读, ordered by combined frequency.
        assertTrue(contains(c, "你号"));
        assertTrue(contains(c, "尼好"));
        assertTrue(contains(c, "尼号"));
        assertTrue(c.size() <= WubiEngine.MAX_CANDIDATES);
        // Pending tail is carried on every local reading.
        List<WubiEngine.Candidate> withTail = e.decode("974982419");
        assertTrue(withTail.size() >= 2);
        for (WubiEngine.Candidate cand : withTail) {
            assertTrue(cand.text.endsWith("9"));
        }
    }

    @Test
    public void unknownCodeShowsPlaceholderAndNeverCrashes() {
        WubiEngine e = engine();
        assertEquals("□", e.decode("1111").get(0).text);
        assertEquals("你□", e.decode("97491111").get(0).text);
        assertNotNull(e.decode("99999999"));
        assertNotNull(e.decode("0000"));
        assertEquals(0, e.decode("0000").size());
        assertEquals(0, e.decode("").size());
        assertEquals(0, e.decode(null).size());
        // Unloaded engine returns empty.
        WubiEngine empty = new WubiEngine();
        assertEquals(0, empty.decode("9749").size());
        assertEquals(0, empty.blocks("9749").size());
        // Over-long buffer is capped at MAX_BLOCKS.
        StringBuilder longDigits = new StringBuilder();
        for (int i = 0; i < 100; i++) longDigits.append('9');
        List<WubiEngine.Candidate> over = e.decode(longDigits.toString());
        assertNotNull(over);
        assertTrue(over.get(0).text.length() <= WubiEngine.MAX_BLOCKS);
    }

    @Test
    public void loadLinesIgnoresCommentsAndBadRows() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList(
                "# comment",
                "",
                "badrow",
                "你\t9749\t900000",
                " 尼 \t 9749 \t notanumber",
                "bad\t123",
                "多字\t8241\t10"
        ));
        assertTrue(e.isLoaded());
        List<WubiEngine.CharCand> cands = e.blocks("9749").get(0).candidates;
        assertEquals(2, cands.size());
        assertEquals("你", cands.get(0).ch);
        assertEquals("尼", cands.get(1).ch);
        assertEquals(0, e.blocks("8241").get(0).candidates.size());
    }

    private static boolean contains(List<WubiEngine.Candidate> list, String text) {
        for (WubiEngine.Candidate c : list) {
            if (text.equals(c.text)) return true;
        }
        return false;
    }
}
