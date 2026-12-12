// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.content.Context
import android.content.Intent

internal object StorageAccessCapability {
    const val supportsAllFilesAccess: Boolean = false

    fun hasAllFilesAccess(): Boolean = false

    fun createAllFilesAccessIntent(context: Context): Intent? = null
}
