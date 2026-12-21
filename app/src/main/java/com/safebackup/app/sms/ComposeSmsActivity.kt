package com.safebackup.app.sms

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

/**
 * Required for the default SMS app role (SENDTO smsto:). SystemVault is not a
 * messaging app, so tell the user to switch their default SMS app back.
 */
class ComposeSmsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(
            this,
            "SystemVault cannot send messages. Switch your default SMS app back in Settings.",
            Toast.LENGTH_LONG
        ).show()
        finish()
    }
}
