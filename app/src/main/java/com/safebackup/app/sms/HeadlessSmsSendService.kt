package com.safebackup.app.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Required for the default SMS app role ("respond via message"); not supported. */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
