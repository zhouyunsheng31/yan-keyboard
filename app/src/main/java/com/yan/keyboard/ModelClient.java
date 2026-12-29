package com.yan.keyboard;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Minimal opencode Jev and OpenAI-compatible client. The API key is passed in by the
 * caller (read from local SharedPreferences) and is never stored in source.
 */
public class ModelClient {
    public static final String BASE_URL = "https://opencode.ai/inference/go/openai/v1";
    public static final String CHAT_URL = BASE_URL + "/chat/completions";
    public static final String JEV_URL = "https://opencode.ai/inference/go/systemone/v1/systemone";
    public static final String JEV_UA = "pi/0.9.7";
    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";
    public static final String DEFAULT_EFFORT = "low";
    public static final String EFFORT_LOW = "low";
    public static final String EFFORT_NONE = "none";
    public static final int MAX_TOKENS = 3000;
    public static final int CONNECT_TIMEOUT_MS = 10_000;
    public static final int READ_TIMEOUT_MS = 20_000;
    public static final String USER_AGENT = "pi/1.10.0";

    private final String sessionId;
    private volatile HttpURLConnection active;

    public ModelClient() {
        this(UUID.randomUUID().toString());
    }

    ModelClient(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public static final class Result {
        public final boolean success;
        public final String content;
        public final String error;
        public final int httpCode;
        public final long latencyMs;
        public final boolean cancelled;

        Result(boolean success, String content, String error, int httpCode,
               long latencyMs, boolean cancelled) {
            this.success = success;
            this.content = content;
            this.error = error;
            this.httpCode = httpCode;
            this.latencyMs = latencyMs;
            this.cancelled = cancelled;
        }

        static Result failure(String error, int httpCode, long latencyMs, boolean cancelled) {
            return new Result(false, "", error, httpCode, latencyMs, cancelled);
        }
    }

    static String normalizeModel(String model) {
        if (model == null) return DEFAULT_MODEL;
        String m = model.trim();
        return m.isEmpty() ? DEFAULT_MODEL : m;
    }

    static String normalizeEffort(String effort) {
        if (effort == null) return DEFAULT_EFFORT;
        String e = effort.trim().toLowerCase(java.util.Locale.ROOT);
        if (EFFORT_NONE.equals(e)) return EFFORT_NONE;
        return EFFORT_LOW;
    }

    /** Builds the request JSON for a model sentence-selection call. */
    static String buildSelectionBody(String model, String effort,
                                     List<WubiEngine.Block> blocks) {
        return buildSelectionBody(model, effort, blocks, "");
    }

    static String buildSelectionBody(String model, String effort, List<WubiEngine.Block> blocks,
                                     String context) {
        String userPrompt = ModelPrompt.buildUserPrompt(blocks, context);
        return buildBody(normalizeModel(model), normalizeEffort(effort),
                ModelPrompt.SYSTEM_PROMPT, userPrompt, MAX_TOKENS);
    }

    /** Builds the short "只回复OK" connectivity test request JSON. */
    static String buildTestBody(String model) {
        return buildBody(normalizeModel(model), EFFORT_NONE, null, "只回复OK", 64);
    }

    static String buildBody(String model, String effort, String systemPrompt,
                            String userPrompt, int maxTokens) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        sb.append("\"model\":").append(Json.quote(model));
        sb.append(",\"messages\":[");
        boolean needComma = false;
        if (systemPrompt != null) {
            sb.append("{\"role\":\"system\",\"content\":")
                    .append(Json.quote(systemPrompt)).append('}');
            needComma = true;
        }
        if (needComma) sb.append(',');
        sb.append("{\"role\":\"user\",\"content\":")
                .append(Json.quote(userPrompt)).append('}');
        sb.append("],\"max_tokens\":").append(maxTokens);
        sb.append(",\"temperature\":0");
        sb.append(",\"reasoning_effort\":").append(Json.quote(effort));
        sb.append('}');
        return sb.toString();
    }

    /** Cancels the in-flight request, if any (safe from any thread). */
    public void cancel() {
        HttpURLConnection c = active;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Sentence selection call: full 3000-token budget, configured effort. */
    public Result chooseSentence(String apiKey, String model, String effort,
                                 List<WubiEngine.Block> blocks, String context) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return Result.failure("未配置 API Key", 0, 0, false);
        }
        if (ModelPrompt.completeBlockCount(blocks) == 0) {
            return Result.failure("没有可用的完整键码", 0, 0, false);
        }
        String body = buildSelectionBody(model, effort, blocks, context);
        return post(apiKey.trim(), body, null);
    }

    /** One short request asking the model to reply "OK". */
    public Result testConnection(String apiKey, String model) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return Result.failure("未配置 API Key", 0, 0, false);
        }
        return post(apiKey.trim(), buildTestBody(model), null);
    }

    Result chooseJev(String apiKey, JevPrompt.Request request) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return Result.failure("未配置 API Key", 0, 0, false);
        }
        return post(apiKey.trim(), request.body, request);
    }

    private Result post(String apiKey, String body, JevPrompt.Request jev) {
        long start = System.nanoTime();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(jev == null ? CHAT_URL : JEV_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", jev == null ? USER_AGENT : JEV_UA);
            conn.setRequestProperty("x-opencode-client", "pi");
            conn.setRequestProperty("x-opencode-session", sessionId);
            active = conn;
            if (Thread.currentThread().isInterrupted()) {
                return Result.failure("已取消", 0, 0, true);
            }

            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
                out.flush();
            }

            int code = conn.getResponseCode();
            long latency = (System.nanoTime() - start) / 1_000_000L;
            if (code < 200 || code >= 300) {
                // Don't surface remote text, which could echo submitted text or credentials.
                return Result.failure("HTTP " + code, code, latency, false);
            }
            String text = readAll(conn.getInputStream());
            latency = (System.nanoTime() - start) / 1_000_000L;
            String content = jev == null ? extractContent(text) : jev.resolve(JevPrompt.extractChoice(text));
            if (content == null || content.trim().isEmpty()) {
                String err = jev == null ? "模型未返回正文（可尝试推理强度 none）" : "模型未返回有效候选编号";
                return Result.failure(err, code, latency, false);
            }
            return new Result(true, content.trim(), "", code, latency, false);
        } catch (IOException e) {
            long latency = (System.nanoTime() - start) / 1_000_000L;
            boolean cancelled = Thread.currentThread().isInterrupted();
            return Result.failure(cancelled ? "已取消" : e.getClass().getSimpleName(), 0, latency, cancelled);
        } catch (RuntimeException e) {
            long latency = (System.nanoTime() - start) / 1_000_000L;
            return Result.failure(e.getClass().getSimpleName(), 0, latency, false);
        } finally {
            if (conn != null) {
                if (active == conn) active = null;
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
            if (bos.size() > 1_000_000) break; // safety cap
        }
        try {
            in.close();
        } catch (IOException ignored) {
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Returns choices[0].message.content, or null if absent/empty. */
    static String extractContent(String responseText) {
        try {
            Map<String, Object> root = Json.parseObject(responseText);
            Object choicesObj = root.get("choices");
            if (!(choicesObj instanceof List)) return null;
            List<?> choices = (List<?>) choicesObj;
            if (choices.isEmpty()) return null;
            Object first = choices.get(0);
            if (!(first instanceof Map)) return null;
            Object msgObj = ((Map<?, ?>) first).get("message");
            if (!(msgObj instanceof Map)) return null;
            Object content = ((Map<?, ?>) msgObj).get("content");
            if (content instanceof String) return (String) content;
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

}
