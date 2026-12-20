package com.airfall.agent

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle

class ConfirmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("confirm_id").orEmpty()
        val summary = intent.getStringExtra("summary") ?: "The agent wants to perform an action."
        val countdown = intent.getDoubleExtra("countdown_s", 0.0).toInt()
        val detail = if (countdown > 0) "$summary\n\nThis approval expires in $countdown seconds." else summary
        AlertDialog.Builder(this)
            .setTitle("Airfall needs approval")
            .setMessage(detail)
            .setCancelable(false)
            .setNegativeButton("Deny") { _, _ -> BrainClient.replyToConfirmation(id, false); finish() }
            .setPositiveButton("Allow once") { _, _ -> BrainClient.replyToConfirmation(id, true); finish() }
            .setOnCancelListener { BrainClient.replyToConfirmation(id, false); finish() }
            .show()
    }
}
