package com.deskpad.offline.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;

/**
 * Pure Android SDK biometric helper (NO AndroidX / NO third-party libraries).
 * Uses BiometricPrompt (API 28+) and BiometricManager (API 29+) for local-only
 * fingerprint / face unlock alongside the 4-digit PIN fallback.
 */
final class BiometricHelper {
    private BiometricHelper() {}

    static boolean isSupportedApi() {
        return Build.VERSION.SDK_INT >= 28;
    }

    @SuppressWarnings("deprecation")
    static boolean canAuthenticate(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < 28) return false;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                BiometricManager bm = ctx.getSystemService(BiometricManager.class);
                if (bm == null) return false;
                int res = bm.canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators.BIOMETRIC_WEAK);
                return res == BiometricManager.BIOMETRIC_SUCCESS;
            }
            if (Build.VERSION.SDK_INT == 29) {
                BiometricManager bm = ctx.getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            }
            // API 28: check fingerprint hardware feature
            return ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    static String statusText(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) {
            return "Requires Android 9 or newer";
        }
        try {
            int res = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE;
            if (Build.VERSION.SDK_INT >= 30) {
                BiometricManager bm = ctx.getSystemService(BiometricManager.class);
                if (bm != null) {
                    res = bm.canAuthenticate(
                            BiometricManager.Authenticators.BIOMETRIC_STRONG
                                    | BiometricManager.Authenticators.BIOMETRIC_WEAK);
                }
            } else if (Build.VERSION.SDK_INT == 29) {
                BiometricManager bm = ctx.getSystemService(BiometricManager.class);
                if (bm != null) res = bm.canAuthenticate();
            } else {
                return ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
                        ? "Use fingerprint alongside your PIN"
                        : "No biometric sensor available";
            }
            switch (res) {
                case BiometricManager.BIOMETRIC_SUCCESS:
                    return "Unlock with fingerprint or face alongside your PIN";
                case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                    return "No fingerprint or face enrolled in Phone Settings";
                case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE:
                    return "Biometric sensor temporarily unavailable";
                default:
                    return "No biometric hardware available on this phone";
            }
        } catch (Throwable ignored) {
            return "Unavailable on this device";
        }
    }

    static CancellationSignal promptUnlock(
            final Activity activity,
            final Runnable onSuccess,
            final Runnable onDismissed
    ) {
        if (activity == null || Build.VERSION.SDK_INT < 28 || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }
        if (!canAuthenticate(activity)) return null;
        try {
            CancellationSignal signal = new CancellationSignal();
            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity)
                    .setTitle("Unlock DeskPad")
                    .setSubtitle("Verify fingerprint or face to continue")
                    .setNegativeButton("Use PIN", activity.getMainExecutor(), (dialog, which) -> {
                        if (onDismissed != null) onDismissed.run();
                    });
            if (Build.VERSION.SDK_INT >= 30) {
                builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators.BIOMETRIC_WEAK);
            }
            BiometricPrompt prompt = builder.build();
            prompt.authenticate(signal, activity.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    if (onSuccess != null) onSuccess.run();
                }

                @Override
                public void onAuthenticationError(int errorCode, CharSequence errString) {
                    if (onDismissed != null) onDismissed.run();
                }
            });
            return signal;
        } catch (Throwable t) {
            if (onDismissed != null) onDismissed.run();
            return null;
        }
    }
}
