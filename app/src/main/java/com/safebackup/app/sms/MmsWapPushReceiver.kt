package com.safebackup.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Required for the default SMS app role. SystemVault does not download MMS;
 * an MMS that arrives while it holds the role is not stored (see README).
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.w("MmsWapPushReceiver", "MMS received while SystemVault is the default SMS app; not handled")
    }
}
