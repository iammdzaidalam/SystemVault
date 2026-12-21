package com.safebackup.app.sms

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.provider.Telephony

/**
 * Android only lets the default SMS app write to the SMS provider, so SMS
 * restore asks the user to make SystemVault the default SMS app for the
 * duration of the restore, then to switch back.
 */
object DefaultSmsRole {

    fun isDefault(context: Context): Boolean =
        Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    fun currentDefaultPackage(context: Context): String? = Telephony.Sms.getDefaultSmsPackage(context)

    /** Intent that asks the user to make this app the default SMS app, or null if not possible. */
    fun requestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
            if (!roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) return null
            return roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
        }
        @Suppress("DEPRECATION")
        return Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
    }

    /**
     * Intent for giving the role back. Before Android 10 we can ask directly for
     * the previous app; from Android 10 an app cannot request a role for another
     * app, so this opens the system "Default apps" screen.
     */
    fun switchBackIntent(previousPackage: String?): Intent =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && previousPackage != null) {
            @Suppress("DEPRECATION")
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, previousPackage)
        } else {
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        }
}
