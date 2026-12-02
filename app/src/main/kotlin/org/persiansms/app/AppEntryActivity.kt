package org.persiansms.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import org.persiansms.app.sms.SmsComposeRequest

class AppEntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            // Rebuild public intents so URI grants and private navigation arguments cannot cross this boundary.
            val target = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            when (intent.action) {
                Intent.ACTION_MAIN -> startActivity(target)
                Intent.ACTION_SENDTO -> if (BuildConfig.DEBUG && resources.getBoolean(R.bool.sms_role_ready)) {
                    SmsComposeRequest.from(intent)?.let { request ->
                        startActivity(request.writeTo(target))
                    }
                }
            }
        }
        finish()
    }
}
