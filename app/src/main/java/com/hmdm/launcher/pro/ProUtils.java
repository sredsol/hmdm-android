/*
 * Headwind MDM: Open Source Android MDM Software
 * https://h-mdm.com
 *
 * Copyright (C) 2019 Headwind Solutions LLC (http://h-sms.com)
 * SREDSOL LearningOS MDM extensions (Apache-2.0): native Android Device Owner
 * Lock-Task Kiosk, Status Bar blocking, and system-app hiding.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.hmdm.launcher.pro;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Build;
import android.util.Log;
import android.view.View;

import com.hmdm.launcher.Const;
import com.hmdm.launcher.R;
import com.hmdm.launcher.helper.SettingsHelper;
import com.hmdm.launcher.json.Application;
import com.hmdm.launcher.json.ServerConfig;
import com.hmdm.launcher.ui.MainActivity;
import com.hmdm.launcher.util.LegacyUtils;
import com.hmdm.launcher.util.Utils;

import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Native Android Device Owner implementation of Headwind MDM ProUtils hooks
 * for SREDSOL LearningOS campus tablets (Android 10-15+).
 */
public class ProUtils {

    public static boolean isPro() {
        // Return false so MainActivity does not block startup requesting legacy
        // SYSTEM_ALERT_WINDOW / PACKAGE_USAGE_STATS / Accessibility permissions.
        // All native Device Owner kiosk, status-bar, and app-hiding hooks below
        // run without overlays on Android 10-15+.
        return false;
    }

    public static boolean kioskModeRequired(Context context) {
        if (!Utils.isDeviceOwner(context)) {
            return false;
        }
        SettingsHelper settingsHelper = SettingsHelper.getInstance(context);
        if (settingsHelper == null || settingsHelper.getConfig() == null) {
            return false;
        }
        return Boolean.TRUE.equals(settingsHelper.getConfig().getKioskMode());
    }

    public static void initCrashlytics(Context context) {
        // Not used
    }

    public static void sendExceptionToCrashlytics(Throwable e) {
        // Not used
    }

    public static boolean checkAccessibilityService(Context context) {
        return true;
    }

    public static boolean checkUsageStatistics(Context context) {
        return true;
    }

    public static View preventStatusBarExpansion(Activity activity) {
        // Enforced natively via DevicePolicyManager.setStatusBarDisabled in processConfig()
        return null;
    }

    public static View preventApplicationsList(Activity activity) {
        return null;
    }

    public static View createKioskUnlockButton(Activity activity) {
        return null;
    }

    public static boolean isKioskAppInstalled(Context context) {
        SettingsHelper settingsHelper = SettingsHelper.getInstance(context);
        if (settingsHelper == null || settingsHelper.getConfig() == null) {
            return false;
        }
        String mainApp = settingsHelper.getConfig().getMainApp();
        if (mainApp == null || mainApp.trim().isEmpty()) {
            return false;
        }
        if (mainApp.equals(context.getPackageName())) {
            return true;
        }
        return context.getPackageManager().getLaunchIntentForPackage(mainApp) != null;
    }

    public static boolean isKioskModeRunning(Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
        }
        return am.isInLockTaskMode();
    }

    public static Intent getKioskAppIntent(String kioskApp, Activity activity) {
        if (kioskApp == null || kioskApp.trim().isEmpty()) {
            return null;
        }
        if (kioskApp.equals(activity.getPackageName())) {
            return new Intent(activity, MainActivity.class);
        }
        return activity.getPackageManager().getLaunchIntentForPackage(kioskApp);
    }

    // Start COSU kiosk mode (supports both multi-app launcher kiosk and single-app kiosk)
    public static boolean startCosuKioskMode(String kioskApp, Activity activity, boolean enableSettings) {
        if (!Utils.isDeviceOwner(activity)) {
            return false;
        }
        try {
            updateKioskAllowedApps(kioskApp, activity, enableSettings);
            updateKioskOptions(activity);

            if (!isKioskModeRunning(activity)) {
                activity.startLockTask();
                Log.i(Const.LOG_TAG, "Started Lock-Task Kiosk Mode (mainApp=" + kioskApp + ")");
            }

            // Multi-app kiosk: mainApp is com.hmdm.launcher itself.
            // Return false so MainActivity continues drawing the multi-app desktop inside Lock-Task mode.
            if (kioskApp == null || kioskApp.equals(activity.getPackageName())) {
                return false;
            }

            // Single-app kiosk: launch the target kiosk app on top.
            Intent launchIntent = getKioskAppIntent(kioskApp, activity);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(launchIntent);
                return true;
            }
        } catch (Throwable t) {
            Log.e(Const.LOG_TAG, "Failed to start Lock-Task Kiosk Mode", t);
        }
        return false;
    }

    // Set/update kiosk mode options (LockTask features on Android 9+)
    public static void updateKioskOptions(Activity activity) {
        if (!Utils.isDeviceOwner(activity) || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        DevicePolicyManager dpm = (DevicePolicyManager) activity.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) {
            return;
        }
        ComponentName admin = LegacyUtils.getAdminComponentName(activity);
        SettingsHelper settingsHelper = SettingsHelper.getInstance(activity);
        ServerConfig config = settingsHelper != null ? settingsHelper.getConfig() : null;

        int flags = DevicePolicyManager.LOCK_TASK_FEATURE_NONE;
        if (config != null) {
            boolean isMultiAppLauncher = activity.getPackageName().equals(config.getMainApp());
            if (Boolean.TRUE.equals(config.getKioskHome()) || isMultiAppLauncher) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_HOME;
            }
            if (Boolean.TRUE.equals(config.getKioskRecents())) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW;
            }
            if (Boolean.TRUE.equals(config.getKioskNotifications())) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS;
            }
            if (Boolean.TRUE.equals(config.getKioskSystemInfo())) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO;
            }
            if (Boolean.TRUE.equals(config.getKioskKeyguard())) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD;
            }
            if (!Boolean.TRUE.equals(config.getKioskLockButtons())) {
                flags |= DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS;
            }
        }
        try {
            dpm.setLockTaskFeatures(admin, flags);
        } catch (Throwable t) {
            Log.e(Const.LOG_TAG, "Failed to setLockTaskFeatures", t);
        }
    }

    // Update app list allowed inside Lock-Task Kiosk Mode
    public static void updateKioskAllowedApps(String kioskApp, Activity activity, boolean enableSettings) {
        if (!Utils.isDeviceOwner(activity)) {
            return;
        }
        DevicePolicyManager dpm = (DevicePolicyManager) activity.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) {
            return;
        }
        ComponentName admin = LegacyUtils.getAdminComponentName(activity);
        Set<String> allowed = new LinkedHashSet<>();
        allowed.add(activity.getPackageName());
        if (kioskApp != null && !kioskApp.trim().isEmpty()) {
            allowed.add(kioskApp.trim());
        }

        SettingsHelper settingsHelper = SettingsHelper.getInstance(activity);
        ServerConfig config = settingsHelper != null ? settingsHelper.getConfig() : null;
        if (config != null && config.getApplications() != null) {
            for (Application app : config.getApplications()) {
                if (app != null && app.getPkg() != null && !app.isRemove()
                        && (app.isShowIcon() || app.isUseKiosk())) {
                    String pkg = app.getPkg().trim();
                    if (!pkg.isEmpty() && !"com.android.settings".equals(pkg)) {
                        allowed.add(pkg);
                    }
                }
            }
        }
        if (enableSettings) {
            allowed.add("com.android.settings");
        }

        try {
            dpm.setLockTaskPackages(admin, allowed.toArray(new String[0]));
        } catch (Throwable t) {
            Log.e(Const.LOG_TAG, "Failed to setLockTaskPackages", t);
        }
    }

    public static void unlockKiosk(Activity activity) {
        try {
            if (isKioskModeRunning(activity)) {
                activity.stopLockTask();
                Log.i(Const.LOG_TAG, "Stopped Lock-Task Kiosk Mode");
            }
        } catch (Throwable t) {
            Log.e(Const.LOG_TAG, "Failed to stopLockTask", t);
        }

        if (Utils.isDeviceOwner(activity) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                DevicePolicyManager dpm = (DevicePolicyManager) activity.getSystemService(Context.DEVICE_POLICY_SERVICE);
                if (dpm != null) {
                    dpm.setStatusBarDisabled(LegacyUtils.getAdminComponentName(activity), false);
                }
            } catch (Throwable t) {
                Log.e(Const.LOG_TAG, "Failed to re-enable status bar on unlock", t);
            }
        }
    }

    public static void processConfig(Context context, ServerConfig config) {
        if (config == null || !Utils.isDeviceOwner(context)) {
            return;
        }
        DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) {
            return;
        }
        ComponentName admin = LegacyUtils.getAdminComponentName(context);

        // 1. Native Android OS Status Bar blocking (no SYSTEM_ALERT_WINDOW required on Android 15)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                boolean disableStatusBar = Boolean.TRUE.equals(config.getLockStatusBar());
                dpm.setStatusBarDisabled(admin, disableStatusBar);
            } catch (Throwable t) {
                Log.e(Const.LOG_TAG, "Failed to setStatusBarDisabled", t);
            }
        }

        // 2. Enforce OS-level hiding for apps marked action=2 (remove=true) in HMDM
        List<Application> apps = config.getApplications();
        if (apps != null) {
            String selfPkg = context.getPackageName();
            for (Application app : apps) {
                if (app == null || app.getPkg() == null) continue;
                String pkg = app.getPkg().trim();
                if (pkg.isEmpty() || pkg.equals(selfPkg)) continue;
                if (app.isRemove()) {
                    try {
                        dpm.setApplicationHidden(admin, pkg, true);
                    } catch (Throwable t) {
                        Log.w(Const.LOG_TAG, "Could not hide package " + pkg + ": " + t.getMessage());
                    }
                }
            }
        }
    }

    public static void processLocation(Context context, Location location, String provider) {
        // Not used
    }

    public static String getAppName(Context context) {
        return context.getString(R.string.app_name);
    }

    public static String getCopyright(Context context) {
        return "(c) " + Calendar.getInstance().get(Calendar.YEAR) + " " + context.getString(R.string.vendor);
    }
}
