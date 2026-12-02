package com.jeff.fieldnotes;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/** The installed build's version, shown at the bottom of Settings. */
final class AppVersion {
    private AppVersion() {}

    static String label(String name, long code) {
        String version = name == null || name.isBlank() ? "unknown" : name.strip();
        return "Fieldnotes " + version + " (build " + code + ")";
    }

    static String label(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return label(info.versionName, info.getLongVersionCode());
        } catch (PackageManager.NameNotFoundException error) {
            return label(null, 0);
        }
    }
}
