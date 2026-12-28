package com.yan.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class NineKeyEngineTest {

    private static final List<String> SMALL = Arrays.asList(
            "你\t64\t900000",
            "好\t426\t500000",
            "你好\t64426\t50000",
            "中\t94664\t800000",
            "国\t486\t700000",
            "中国\t94664486\t80000",
            "哈\t42\t50000",
            "大\t32\t400000",
            "家\t542\t300000",
            "大家\t32542\t20000",
            "学\t983\t300000",
            "校\t9426\t200000",
            "学校\t9839426\t40000",
            "我\t96\t1000000",
            "有\t96\t800000",
            "又\t96\t600000"
    );

    @Test
    public void digitMappingCoversAlphabet() {
        assertEquals('2', NineKeyEngine.digitForLetter('a'));
        assertEquals('2', NineKeyEngine.digitForLetter('b'));
        assertEquals('2', NineKeyEngine.digitForLetter('c'));
        assertEquals('3', NineKeyEngine.digitForLetter('d'));
        assertEquals('3', NineKeyEngine.digitForLetter('f'));
        assertEquals('4', NineKeyEngine.digitForLetter('g'));
        assertEquals('4', NineKeyEngine.digitForLetter('i'));
        assertEquals('5', NineKeyEngine.digitForLetter('j'));
        assertEquals('5', NineKeyEngine.digitForLetter('l'));
        assertEquals('6', NineKeyEngine.digitForLetter('m'));
        assertEquals('6', NineKeyEngine.digitForLetter('o'));
        assertEquals('7', NineKeyEngine.digitForLetter('p'));
        assertEquals('7', NineKeyEngine.digitForLetter('s'));
        assertEquals('8', NineKeyEngine.digitForLetter('t'));
        assertEquals('8', NineKeyEngine.digitForLetter('v'));
        assertEquals('9', NineKeyEngine.digitForLetter('w'));
        assertEquals('9', NineKeyEngine.digitForLetter('z'));
        assertEquals('2', NineKeyEngine.digitForLetter('A'));
        assertEquals(0, NineKeyEngine.digitForLetter('1'));
        assertEquals(0, NineKeyEngine.digitForLetter('中'));

        assertEquals("abc", NineKeyEngine.lettersForDigit('2'));
        assertEquals("def", NineKeyEngine.lettersForDigit('3'));
        assertEquals("ghi", NineKeyEngine.lettersForDigit('4'));
        assertEquals("jkl", NineKeyEngine.lettersForDigit('5'));
        assertEquals("mno", NineKeyEngine.lettersForDigit('6'));
        assertEquals("pqrs", NineKeyEngine.lettersForDigit('7'));
        assertEquals("tuv", NineKeyEngine.lettersForDigit('8'));
        assertEquals("wxyz", NineKeyEngine.lettersForDigit('9'));
        assertEquals("", NineKeyEngine.lettersForDigit('0'));
        assertEquals("", NineKeyEngine.lettersForDigit('1'));
    }

    @Test
    public void encodePinyin() {
        assertEquals("64426", NineKeyEngine.encodePinyin("nihao"));
        assertEquals("94664486", NineKeyEngine.encodePinyin("zhongguo"));
        assertEquals("9839426", NineKeyEngine.encodePinyin("xuexiao"));
        assertEquals("32542", NineKeyEngine.encodePinyin("dajia"));
        assertEquals("", NineKeyEngine.encodePinyin(""));
    }

    @Test
    public void decodesWordWithDictionaryEntry() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(SMALL);
        List<NineKeyEngine.Candidate> c = engine.decode("64426");
        assertTrue(c.size() >= 1);
        assertEquals("你好", c.get(0).text);
        assertTrue(c.size() <= NineKeyEngine.MAX_CANDIDATES);
    }

    @Test
    public void decodesWholeSentenceWithTwoWords() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(SMALL);
        assertEquals("中国", engine.decode("94664486").get(0).text);
        assertEquals("大家", engine.decode("32542").get(0).text);
        assertEquals("学校", engine.decode("9839426").get(0).text);
        assertEquals("你好", engine.decode("6442").get(0).text);
    }

    @Test
    public void singleCharacterFallbackCoversUnknownWords() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(Arrays.asList("你\t64\t900000", "好\t426\t500000"));
        List<NineKeyEngine.Candidate> c = engine.decode("64426");
        assertEquals("你好", c.get(0).text);
    }

    @Test
    public void ambiguousKeyOrdersByFrequency() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(SMALL);
        List<NineKeyEngine.Candidate> c = engine.decode("96");
        assertTrue(c.size() >= 3);
        assertEquals("我", c.get(0).text);
        assertEquals("有", c.get(1).text);
        assertEquals("又", c.get(2).text);
    }

    @Test
    public void noSolutionReturnsEmptyWithoutCrash() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(SMALL);
        assertNotNull(engine.decode("999999"));
        assertEquals(0, engine.decode("999999").size());
        assertEquals(0, engine.decode("1111").size());
        assertEquals(0, engine.decode("0000").size());
        assertEquals(0, engine.decode("").size());
        assertEquals(0, engine.decode(null).size());
        // Unloaded engine must also be safe.
        NineKeyEngine empty = new NineKeyEngine();
        assertEquals(0, empty.decode("64426").size());
        // Over-long buffer must not crash.
        StringBuilder longDigits = new StringBuilder();
        for (int i = 0; i < 80; i++) longDigits.append('9');
        assertNotNull(engine.decode(longDigits.toString()));
    }

    @Test
    public void loadLinesIgnoresCommentsAndBadRows() {
        NineKeyEngine engine = new NineKeyEngine();
        engine.loadLines(Arrays.asList(
                "# comment line",
                "",
                "badrow",
                " 你 \t 64 \t notanumber",
                "好\t426\t500000"
        ));
        List<NineKeyEngine.Candidate> c = engine.decode("64");
        assertEquals(1, c.size());
        assertEquals("你", c.get(0).text);
        assertEquals("你", engine.decode("64").get(0).text);
        assertTrue(engine.isLoaded());
    }
}
