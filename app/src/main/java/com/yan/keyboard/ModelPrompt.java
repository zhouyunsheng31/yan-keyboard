package com.yan.keyboard;

import java.util.List;

/** Builds the opencode prompt and cleans up the model's sentence reply. */
public final class ModelPrompt {
    /** Max candidates per block sent to the model (same as fair-compare eval). */
    public static final int PROMPT_CANDIDATES = 12;

    public static final String SYSTEM_PROMPT =
            "你是中文输入法解码器。用户用五笔九键键盘输入，下面给出每个输入单元的键码和候选字。"
                    + "请根据整句上下文和语义，为每个单元选出最可能的一个字，拼成完整中文句子。"
                    + "即使句中可能夹有英文，也只输出汉字，不要任何解释、数字、空格或标点，"
                    + "输出字数与输入单元数一致。";

    private ModelPrompt() {
    }

    /**
     * Builds the user prompt: one line per complete 4-digit block,
     * "序号. 键码 四位数字 候选：字/字/...". Pending tail blocks are skipped.
     */
    public static String buildUserPrompt(List<WubiEngine.Block> blocks) {
        StringBuilder sb = new StringBuilder();
        sb.append("每个输入单元按顺序对应句子里的一个字，请输出完整句子（只输出汉字）：\n");
        int idx = 0;
        boolean first = true;
        for (WubiEngine.Block b : blocks) {
            if (b == null || !b.complete) continue;
            idx++;
            if (!first) sb.append('\n');
            first = false;
            sb.append(idx).append(". 键码 ").append(b.digits).append(" 候选：");
            if (b.candidates == null || b.candidates.isEmpty()) {
                sb.append("（无）");
                continue;
            }
            int n = Math.min(b.candidates.size(), PROMPT_CANDIDATES);
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append('/');
                sb.append(b.candidates.get(i).ch);
            }
        }
        return sb.toString();
    }

    public static int completeBlockCount(List<WubiEngine.Block> blocks) {
        int n = 0;
        if (blocks != null) {
            for (WubiEngine.Block b : blocks) {
                if (b != null && b.complete) n++;
            }
        }
        return n;
    }

    public static boolean isHan(char c) {
        return (c >= '\u4E00' && c <= '\u9FFF') || (c >= '\u3400' && c <= '\u4DBF');
    }

    /** Keeps only Han characters from a model reply. */
    public static String extractHan(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (isHan(c)) sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Turns a raw model reply into composing text for the current blocks.
     * Returns null when no Han character can be used (caller falls back to the
     * local top1). Extra Han chars are truncated; missing ones are padded from
     * localTop1. Any pending tail digits are appended verbatim.
     */
    public static String applyToLocalTop1(String rawModelText, List<WubiEngine.Block> blocks,
                                          String localTop1) {
        if (blocks == null) return null;
        int n = completeBlockCount(blocks);
        if (n <= 0) return null;
        String han = extractHan(rawModelText);
        if (han.isEmpty()) return null;
        if (han.length() > n) han = han.substring(0, n);
        StringBuilder tail = new StringBuilder();
        for (WubiEngine.Block b : blocks) {
            if (b != null && !b.complete) tail.append(b.digits);
        }
        String local = localTop1 == null ? "" : localTop1;
        StringBuilder out = new StringBuilder(n + tail.length());
        out.append(han);
        for (int i = han.length(); i < n; i++) {
            char c = i < local.length() ? local.charAt(i) : WubiEngine.UNKNOWN_CHAR;
            out.append(c);
        }
        out.append(tail);
        return out.toString();
    }
}
