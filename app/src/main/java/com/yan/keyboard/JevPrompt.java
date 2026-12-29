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
        private final Map<String, String> readings;

        Request(String model, String state, Map<String, String> options, Map<String, String> readings) {
            this.options = options;
            this.readings = readings;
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
            return readings.get(choice);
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
            String text = candidate.text;
            String sentence;
            if (text.length() == n + tail.length() && text.endsWith(tail)) {
                sentence = text.substring(0, n);
            } else if (candidate.corrected && ((tail.length() == 1 && text.length() == n)
                    || (tail.length() == 3 && text.length() == n + 1))) {
                // Manual/editing re-segmentation consumes what normally looks like a pending tail.
                sentence = text;
            } else {
                continue;
            }
            if (!PersonalMemory.isHanText(sentence)) continue; // No placeholders or pending-only options.
            (candidate.corrected ? corrected : strict).putIfAbsent(text, sentence);
        }
        Map<String, String> options = new LinkedHashMap<>();
        Map<String, String> readings = new LinkedHashMap<>();
        StringBuilder shifted = new StringBuilder();
        int idx = 0;
        for (Map.Entry<String, String> entry : strict.entrySet()) {
            String id = "C" + ++idx;
            options.put(id, entry.getValue());
            readings.put(id, entry.getKey());
        }
        idx = 0;
        for (Map.Entry<String, String> entry : corrected.entrySet()) {
            if (strict.containsKey(entry.getKey())) continue;
            String id = "E" + ++idx;
            options.put(id, entry.getValue());
            readings.put(id, entry.getKey());
            if (!entry.getKey().equals(entry.getValue() + tail)) shifted.append(' ').append(id);
        }
        String state = "九键五笔输入法：根据完整候选选出最自然的中文。\n" + EditorContext.prefix(context)
                + "当前输入（每四位对应一字）：" + digits
                + "\nC 开头是严格码候选，E 开头是单处手误纠错候选；两类均可选择。";
        if (shifted.length() > 0) state += "\n已重新分段并用完尾键的纠错候选：" + shifted;
        return new Request(model, state, options, readings);
    }

    static Request test(String model) {
        Map<String, String> options = new LinkedHashMap<>();
        options.put("C1", "你好");
        options.put("C2", "你号");
        return new Request(model, "连接测试：请选择最自然的问候语。", options, options);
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
