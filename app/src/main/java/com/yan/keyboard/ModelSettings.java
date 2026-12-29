package com.yan.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Local settings for optional opencode and personalization. */
public final class ModelSettings {
    public static final String PREFS_NAME = "yan_keyboard_settings";
    private static final String KEY_API_KEY = "opencode_api_key";
    private static final String KEY_MODEL = "opencode_model"; // Keep existing DeepSeek configuration.
    private static final String KEY_JEV_MODEL = "jev_model";
    private static final String KEY_ENGINE = "ai_engine";
    private static final String KEY_EFFORT = "opencode_reasoning_effort";
    private static final String KEY_AI_ENABLED = "ai_sentence_enabled";
    private static final String KEY_CONTEXT = "ai_editor_context";
    private static final String KEY_MEMORY = "local_memory_enabled";

    public enum Engine { JEV, OPENAI }

    private ModelSettings() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getApiKey(Context context) {
        return prefs(context).getString(KEY_API_KEY, "");
    }

    public static Engine getEngine(Context context) {
        return Engine.OPENAI.name().equals(prefs(context).getString(KEY_ENGINE, ""))
                ? Engine.OPENAI : Engine.JEV;
    }

    public static String getModel(Context context, Engine engine) {
        return engine == Engine.JEV
                ? JevPrompt.normalizeModel(prefs(context).getString(KEY_JEV_MODEL, ""))
                : ModelClient.normalizeModel(prefs(context).getString(KEY_MODEL, ""));
    }

    public static String getEffort(Context context) {
        return ModelClient.normalizeEffort(prefs(context).getString(KEY_EFFORT, ""));
    }

    public static boolean isAiEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AI_ENABLED, true);
    }

    public static boolean isContextEnabled(Context context) {
        return prefs(context).getBoolean(KEY_CONTEXT, false);
    }

    public static boolean isMemoryEnabled(Context context) {
        return prefs(context).getBoolean(KEY_MEMORY, false);
    }

    public static void setMemoryEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_MEMORY, enabled).apply();
    }

    public static boolean isConfigured(Context context) {
        return !getApiKey(context).trim().isEmpty();
    }

    public static void save(Context context, String apiKey, Engine engine, String jevModel,
                            String openAiModel, String effort, boolean aiEnabled,
                            boolean contextEnabled) {
        prefs(context).edit()
                .putString(KEY_API_KEY, apiKey == null ? "" : apiKey.trim())
                .putString(KEY_ENGINE, engine.name())
                .putString(KEY_JEV_MODEL, JevPrompt.normalizeModel(jevModel))
                .putString(KEY_MODEL, ModelClient.normalizeModel(openAiModel))
                .putString(KEY_EFFORT, ModelClient.normalizeEffort(effort))
                .putBoolean(KEY_AI_ENABLED, aiEnabled)
                .putBoolean(KEY_CONTEXT, contextEnabled)
                .apply();
    }
}
