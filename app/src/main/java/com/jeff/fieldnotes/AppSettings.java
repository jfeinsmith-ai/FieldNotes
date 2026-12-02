package com.jeff.fieldnotes;

import android.content.Context;
import android.content.SharedPreferences;

/** The one preferences file for engine and model choices. API keys never go here; see {@link KeyVault}. */
final class AppSettings {
    private AppSettings() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
