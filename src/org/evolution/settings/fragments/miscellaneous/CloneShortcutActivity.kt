/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.evolution.settings.fragments.miscellaneous

import android.app.Activity
import android.os.Bundle

/** Opens the clone of an app from a pinned home screen shortcut. */
class CloneShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val packageName = intent?.getStringExtra(EXTRA_PACKAGE)
        if (!packageName.isNullOrEmpty()) {
            val label = runCatching {
                packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
            }.getOrDefault(packageName)
            // The error toast of open() covers a clone that is gone.
            CloneManagerBackend.open(this, packageName, label)
            if (!CloneManagerBackend.isCloneInstalled(this, packageName)) {
                CloneManagerBackend.disableHomeShortcut(this, packageName)
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
    }
}
