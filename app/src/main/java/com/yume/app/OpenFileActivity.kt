package com.yume.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where a file manager's "Open with Yume Lab" lands for a `.yume` file. It
 * hands the file (and the permission to read it) on to the one Yume Lab
 * window, which opens it, and goes away. Launching [MainActivity] straight
 * from a file manager would put a second editor into the file manager's task,
 * and two editors could change the same project at once.
 */
class OpenFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (uri != null) {
            val forward = Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri, intent.type)
                .addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            runCatching { startActivity(forward) }
        }
        finish()
    }
}
