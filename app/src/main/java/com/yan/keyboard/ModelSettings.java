package com.yan.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Local settings for the optional opencode model integration. */
public final class ModelSettings {
    public static final String PREFS_NAME = "yan_keyboard_settings";
    public static final String KEY_API_KEY = "opencode_api_key";
    public static final String KEY_MODEL = "opencode_model";
    public static final String KEY_EFFORT = "opencode_reasoning_effort";
    public static final String KEY_AI_ENABLED = "ai_sentence_enabled";

    private ModelSettings() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getApiKey(Context context) {
        return prefs(context).getString(KEY_API_KEY, "");
    }

    public static String getModel(Context context) {
        String m = prefs(context).getString(KEY_MODEL, ModelClient.DEFAULT_MODEL);
        return ModelClient.normalizeModel(m);
    }

    public static String getEffort(Context context) {
        String e = prefs(context).getString(KEY_EFFORT, ModelClient.DEFAULT_EFFORT);
        return ModelClient.normalizeEffort(e);
    }

    public static boolean isAiEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AI_ENABLED, true);
    }

    public static boolean isConfigured(Context context) {
        String key = getApiKey(context);
        return key != null && !key.trim().isEmpty();
    }

    public static void save(Context context, String apiKey, String model, String effort,
                            boolean aiEnabled) {
        prefs(context).edit()
                .putString(KEY_API_KEY, apiKey == null ? "" : apiKey.trim())
                .putString(KEY_MODEL, ModelClient.normalizeModel(model))
                .putString(KEY_EFFORT, ModelClient.normalizeEffort(effort))
                .putBoolean(KEY_AI_ENABLED, aiEnabled)
                .apply();
    }
}
