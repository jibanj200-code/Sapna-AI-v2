package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val META_PREFS_NAME = "sapna_appcheck_meta"
private const val KEY_HAS_HARNESS_DEBUG_TOKEN = "has_harness_debug_token_"

@Volatile
private var isAppCheckConfigured: Boolean = false

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val incomingDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
        if (isAppCheckConfigured && incomingDebugToken.isNullOrEmpty()) {
            return
        }

        if (BuildConfig.DEBUG) {
            val hasHarnessToken = persistHarnessDebugTokenIfPresent(context, intent)
            if (hasHarnessToken) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                isAppCheckConfigured = true
                Log.d(TAG, "DebugAppCheckProviderFactory installed with harness token.")
                return
            }

            // On a standalone/sideloaded debug build running on a physical device outside AI Studio,
            // DebugAppCheckProviderFactory generates an unregistered UUID that fails with HTTP 403.
            // Fall back to reCAPTCHA Enterprise when recaptcha_site_key is configured.
            if (installRecaptchaProviderIfAvailable(context)) {
                isAppCheckConfigured = true
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for standalone debug build.")
            } else {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                isAppCheckConfigured = true
                Log.w(TAG, "No debug token or reCAPTCHA site key found; installed DebugAppCheckProviderFactory.")
            }
        } else {
            if (installRecaptchaProviderIfAvailable(context)) {
                isAppCheckConfigured = true
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

fun persistHarnessDebugTokenIfPresent(context: Context, intent: Intent?): Boolean {
    return try {
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val metaPrefs = context.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
        val metaKey = "$KEY_HAS_HARNESS_DEBUG_TOKEN$persistenceKey"
        val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

        if (!debugToken.isNullOrEmpty()) {
            val debugPrefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            // Synchronous commit ensures the debug secret is persisted before provider init.
            debugPrefs.edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .commit()
            metaPrefs.edit()
                .putBoolean(metaKey, true)
                .commit()
            Log.d(TAG, "App Check debug secret configured successfully.")
            true
        } else {
            val previouslyProvided = metaPrefs.getBoolean(metaKey, false)
            if (!previouslyProvided) {
                Log.w(TAG, "No harness debug token found in Intent extra.")
            }
            previouslyProvided
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed checking harness debug token", e)
        false
    }
}

private fun installRecaptchaProviderIfAvailable(context: Context): Boolean {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return false
    }
    val siteKey = context.getString(resId)
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return false
    }
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    return true
}
