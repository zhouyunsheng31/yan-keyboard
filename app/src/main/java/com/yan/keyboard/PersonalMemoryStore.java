package com.yan.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Called only on the main thread by the same-process settings screen and IME. */
final class PersonalMemoryStore {
    private static final String KEY = "confirmed_han_v1";
    private static PersonalMemoryStore instance;
    private final SharedPreferences prefs;
    private PersonalMemory memory;

    private PersonalMemoryStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("yan_keyboard_memory", Context.MODE_PRIVATE);
        memory = PersonalMemory.decode(prefs.getString(KEY, ""));
    }

    static PersonalMemoryStore get(Context context) {
        if (instance == null) instance = new PersonalMemoryStore(context);
        return instance;
    }

    PersonalMemory value() { return memory; }

    void learn(String text) {
        if (memory.learn(text)) prefs.edit().putString(KEY, memory.encode()).apply();
    }

    void clear() {
        memory = new PersonalMemory();
        prefs.edit().remove(KEY).apply();
    }
}
