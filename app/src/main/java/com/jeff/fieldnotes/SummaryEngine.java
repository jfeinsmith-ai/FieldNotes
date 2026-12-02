package com.jeff.fieldnotes;

import android.content.Context;
import android.content.SharedPreferences;

/** Where summaries are written: on the phone, or by a cloud model with the user's own API key. */
enum SummaryEngine {
    ON_DEVICE("On-device", "", null, ""),
    ANTHROPIC("Anthropic Claude", "claude-opus-5-5",
        new KeyVault("fieldnotes-anthropic", "anthropic-key.enc", "Anthropic"),
        "Create a key in the Claude Console under Settings > API keys."),
    OPENAI("OpenAI", "gpt-6.2-astra",
        new KeyVault("fieldnotes-openai", "openai-key.enc", "OpenAI"),
        "Create a key in the OpenAI platform dashboard under API keys.");

    private static final String PREF = "summary_engine";
    final String title;
    final String defaultModel;
    final KeyVault key;
    final String keyHint;

    SummaryEngine(String title, String defaultModel, KeyVault key, String keyHint) {
        this.title = title;
        this.defaultModel = defaultModel;
        this.key = key;
        this.keyHint = keyHint;
    }

    boolean cloud() {
        return key != null;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static SummaryEngine selected(Context context) {
        String name = prefs(context).getString(PREF, "");
        for (SummaryEngine engine : values()) if (engine.name().equals(name)) return engine;
        return ON_DEVICE;
    }

    void select(Context context) {
        prefs(context).edit().putString(PREF, name()).apply();
    }

    String model(Context context) {
        if (!cloud()) return "";
        String model = prefs(context).getString(PREF + "_model_" + name(), "").strip();
        return validModel(model) ? model : defaultModel;
    }

    void setModel(Context context, String model) {
        String value = model.strip();
        prefs(context).edit().putString(PREF + "_model_" + name(), value.equals(defaultModel) ? "" : value).apply();
    }

    static boolean validModel(String model) {
        return model.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}");
    }

    /** The label for the engine as used for a summary, such as "Anthropic Claude · claude-opus-5-5". */
    String label(Context context) {
        return cloud() ? title + " · " + model(context) : "On-device Qwen";
    }
}
