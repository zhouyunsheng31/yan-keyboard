package com.yan.keyboard;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Numbered whole-sentence choices. The server can select, not invent, a reading. */
final class JevPrompt {
    static final String DEFAULT_MODEL = "jev-1.16";
    private static final String INSTRUCTIONS = "选择最像用户要输入的一句，考虑语法、搭配和前文，只选择一个候选。";

    private JevPrompt() {}

    static String normalizeModel(String model) {
        return model == null || model.trim().isEmpty() ? DEFAULT_MODEL : model.trim();
    }

    static final class Request {
        final Map<String, String> options;
        final String body;
        final String tail;

        Request(String model, String state, Map<String, String> options, String tail) {
            this.options = options;
            this.tail = tail;
            StringBuilder choices = new StringBuilder("{");
            for (Map.Entry<String, String> option : options.entrySet()) {
                if (choices.length() > 1) choices.append(',');
                choices.append(Json.quote(option.getKey())).append(':').append(Json.quote(option.getValue()));
            }
            body = "{\"model\":" + Json.quote(normalizeModel(model)) + ",\"state\":" + Json.quote(state)
                    + ",\"questions\":{\"best\":{\"type\":\"choice\",\"instructions\":" + Json.quote(INSTRUCTIONS)
                    + ",\"criteria\":" + choices + "}}}}";
        }

        String resolve(String choice) {
            String selected = options.get(choice);
            return selected == null ? null : selected + tail;
        }
    }

    static Request selection(String model, String context, List<WubiEngine.Block> blocks,
                             List<WubiEngine.Candidate> candidates) {
        Map<String, String> strict = new LinkedHashMap<>();
        Map<String, String> corrected = new LinkedHashMap<>();
        int n = ModelPrompt.completeBlockCount(blocks);
        String tail = ModelPrompt.pendingTail(blocks);
        StringBuilder digits = new StringBuilder();
        for (WubiEngine.Block b : blocks) if (b.complete) digits.append(' ').append(b.digits);
        for (WubiEngine.Candidate candidate : candidates) {
            // Exclude placeholders, incomplete forms and manual re-segmentation.
            if (candidate.text.length() != n + tail.length() || !candidate.text.endsWith(tail)) continue;
            String sentence = candidate.text.substring(0, n);
            if (!PersonalMemory.isHanText(sentence)) continue;
            Map<String, String> map = candidate.corrected ? corrected : strict;
            if (map.size() < WubiEngine.MAX_CANDIDATES && !map.containsValue(sentence)) {
                map.put("C" + (map.size() + 1), sentence);
            }
        }
        String state = "九键五笔输入法：根据完整候选选出最自然的中文。\n" + EditorContext.prefix(context)
                + "当前输入（每四位对应一字）：" + digits;
        return new Request(model, state, strict.isEmpty() ? corrected : strict, tail);
    }

    static Request test(String model) {
        Map<String, String> options = new LinkedHashMap<>();
        options.put("C1", "你好");
        options.put("C2", "你号");
        return new Request(model, "连接测试：请选择最自然的问候语。", options, "");
    }

    static String extractChoice(String json) {
        try {
            Object answers = Json.parseObject(json).get("answers");
            if (!(answers instanceof Map)) return null;
            Object best = ((Map<?, ?>) answers).get("best");
            if (!(best instanceof Map)) return null;
            Object choice = ((Map<?, ?>) best).get("choice");
            return choice instanceof String ? (String) choice : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
