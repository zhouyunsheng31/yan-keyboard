package com.yan.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class ModelClientTest {

    private static WubiEngine engine() {
        WubiEngine e = new WubiEngine();
        e.loadLines(Arrays.asList(
                "你\t9749\t900000",
                "尼\t9749\t5000",
                "好\t8241\t500000",
                "号\t8241\t400000"
        ));
        return e;
    }

    @Test
    public void buildsPromptForCompleteBlocksOnly() {
        WubiEngine e = engine();
        List<WubiEngine.Block> blocks = e.blocks("974982"); // 你 + pending 82
        String prompt = ModelPrompt.buildUserPrompt(blocks);
        assertTrue(prompt.startsWith("每个输入单元按顺序对应句子里的一个字，请输出完整句子（只输出汉字）：\n"));
        assertTrue(prompt.contains("1. 键码 9749 候选：你/尼"));
        assertFalse(prompt.contains("8241"));
        assertFalse(prompt.contains("2."));

        String full = ModelPrompt.buildUserPrompt(e.blocks("97498241"));
        assertTrue(full.contains("1. 键码 9749 候选：你/尼\n2. 键码 8241 候选：好/号"));
    }

    @Test
    public void promptCandidatesAreCapped() {
        WubiEngine e = new WubiEngine();
        StringBuilder line = new StringBuilder("甲\t1111\t100");
        java.util.List<String> rows = new java.util.ArrayList<>();
        rows.add(line.toString());
        for (int i = 0; i < 30; i++) {
            char ch = (char) ('乙' + i);
            rows.add(ch + "\t1111\t" + (90 - i));
        }
        e.loadLines(rows);
        List<WubiEngine.Block> blocks = e.blocks("1111");
        assertEquals(WubiEngine.MAX_PER_CODE, blocks.get(0).candidates.size());
        String prompt = ModelPrompt.buildUserPrompt(blocks);
        int slashes = 0;
        for (int i = 0; i < prompt.length(); i++) if (prompt.charAt(i) == '/') slashes++;
        assertEquals(ModelPrompt.PROMPT_CANDIDATES - 1, slashes);
    }

    @Test
    public void extractsOnlyHanFromModelReply() {
        assertEquals("你好", ModelPrompt.extractHan("  你好！\nOK 123"));
        assertEquals("", ModelPrompt.extractHan("OK"));
        assertEquals("", ModelPrompt.extractHan(null));

        WubiEngine e = engine();
        List<WubiEngine.Block> blocks = e.blocks("97498241");
        // Normal reply.
        assertEquals("你号", ModelPrompt.applyToLocalTop1("你号。", blocks, "你好"));
        // Short reply padded from local top1, pending tail appended verbatim.
        List<WubiEngine.Block> withTail = e.blocks("974982419");
        assertEquals("你好9", ModelPrompt.applyToLocalTop1("你", withTail, "你好9"));
        // Extra Han chars truncated to the number of blocks.
        assertEquals("你号", ModelPrompt.applyToLocalTop1("你号你好", blocks, "你好"));
        // No Han -> fallback (null).
        assertNull(ModelPrompt.applyToLocalTop1("???", blocks, "你好"));
        assertNull(ModelPrompt.applyToLocalTop1(null, blocks, "你好"));
    }

    @Test
    public void buildsSelectionRequestBody() {
        WubiEngine e = engine();
        String body = ModelClient.buildSelectionBody(null, null, e.blocks("97498241"));
        assertTrue(body.contains("\"model\":\"deepseek-v4.1-flash\""));
        assertTrue(body.contains("\"role\":\"system\""));
        assertTrue(body.contains("\"role\":\"user\""));
        assertTrue(body.contains("\"max_tokens\":3000"));
        assertTrue(body.contains("\"temperature\":0"));
        assertTrue(body.contains("\"reasoning_effort\":\"low\""));
        assertTrue(body.contains("键码 9749 候选：你/尼"));
        assertFalse(body.contains("Authorization"));
        assertNotNull(Json.parse(body));

        String custom = ModelClient.buildSelectionBody("other-model", "none", e.blocks("97498241"));
        assertTrue(custom.contains("\"model\":\"other-model\""));
        assertTrue(custom.contains("\"reasoning_effort\":\"none\""));
    }

    @Test
    public void buildsTestConnectionBody() {
        String body = ModelClient.buildTestBody("deepseek-v4.1-flash");
        assertTrue(body.contains("只回复OK"));
        assertTrue(body.contains("\"reasoning_effort\":\"none\""));
        assertNotNull(Json.parse(body));
        assertEquals(ModelClient.DEFAULT_MODEL, ModelClient.normalizeModel("  "));
        assertEquals(ModelClient.EFFORT_NONE, ModelClient.normalizeEffort("NONE"));
        assertEquals(ModelClient.EFFORT_LOW, ModelClient.normalizeEffort("weird"));
        assertEquals(ModelClient.EFFORT_LOW, ModelClient.normalizeEffort(null));
    }

    @Test
    public void parsesOpenAiCompatibleResponse() {
        String ok = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\\u4f60\\u597d\"}}]}";
        assertEquals("你好", ModelClient.extractContent(ok));
        assertEquals("", ModelClient.extractContent("{\"choices\":[{\"message\":{\"content\":\"\"}}]}"));
        assertNull(ModelClient.extractContent("{\"error\":{\"message\":\"bad key\"}}"));
        assertNull(ModelClient.extractContent("not json"));

        String err = "{\"error\":{\"message\":\"Invalid API key\"}}";
        assertEquals("Invalid API key", ModelClient.extractErrorMessage(err));
        String summary = ModelClient.errorSummary(401, err);
        assertTrue(summary.contains("401"));
        assertTrue(summary.contains("Invalid API key"));
        assertTrue(ModelClient.errorSummary(500, "boom").contains("boom"));
    }

    @Test
    public void sessionIdIsStablePerClient() {
        ModelClient client = new ModelClient();
        assertNotNull(client.getSessionId());
        assertFalse(client.getSessionId().isEmpty());
        assertEquals(client.getSessionId(), client.getSessionId());
        assertFalse(new ModelClient().getSessionId().equals(client.getSessionId()));
    }
}
