package com.bettermifitness.sync

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.bettermifitness.sync.sync.ManualSyncWork

/** Enqueue a one-time sync and open the app without replacing an existing UI. */
class SyncShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) ManualSyncWork.prepare(applicationContext).run()
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
        )
        finish()
    }
}
