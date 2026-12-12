// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.Settings
import androidx.core.net.toUri

internal object StorageAccessCapability {
    const val supportsAllFilesAccess: Boolean = true

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    fun createAllFilesAccessIntent(context: Context): Intent? =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri())
}
