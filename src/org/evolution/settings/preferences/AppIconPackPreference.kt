/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.evolution.settings.preferences

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ThemeEngine
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.widget.Toast
import androidx.preference.ListPreference
import com.android.settings.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AppIconPackPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.dialogPreferenceStyle
) : ListPreference(context, attrs, defStyleAttr) {

    private companion object {
        // Shared by every picker instance: a recreated picker must queue behind a write that is
        // still running, and a selection made on an older instance must not win over a newer one.
        val applyLock = Mutex()
        var applySeq = 0

        // An accepted selection is applied even if its picker goes away (e.g. on rotation).
        val applyScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    private data class Pack(val packageName: String, val label: String)

    private val engine = ThemeEngine.getInstance(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var refreshJob: Job? = null
    private var pickerDialog: ComposeDialogHandle? = null
    private val systemDefault = Pack("", context.getString(R.string.app_icon_pack_system_default))
    private val themeListener = ThemeEngine.ThemeChangeListener { category ->
        if (category == null || category == ThemeEngine.CATEGORY_ICON_PACK) {
            mainHandler.post { refreshPacks() }
        }
    }

    init {
        setSummaryProvider(SimpleSummaryProvider.getInstance())
        // The dialog requires entries, so offer the system default until discovery finishes.
        showPacks(listOf(systemDefault), null)
    }

    override fun onAttached() {
        super.onAttached()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // Stay disabled until the pack list is loaded so the dialog never opens half empty.
        isEnabled = false
        engine?.addThemeChangeListener(themeListener)
        refreshPacks()
    }

    // Open the entries in the Expressive picker like the other list pickers on this page.
    override fun onClick() {
        pickerDialog = openListPicker(this, pickerDialog)
    }

    override fun onDetached() {
        pickerDialog?.dismiss()
        pickerDialog = null
        engine?.removeThemeChangeListener(themeListener)
        scope?.cancel()
        scope = null
        super.onDetached()
    }

    // The new value is committed only after the theme engine has accepted it. Applies run one at a
    // time in selection order, and only the latest selection publishes its result. An accepted
    // selection is not dropped when the picker is detached; only its publication is skipped.
    override fun callChangeListener(newValue: Any?): Boolean {
        val packageName = newValue as? String ?: return false
        refreshJob?.cancel()
        if (scope == null) return false
        val seq = ++applySeq
        applyScope.launch {
            val applied = applyLock.withLock {
                // A newer selection is already queued: skip this write.
                if (seq != applySeq) return@withLock null
                withContext(Dispatchers.IO) {
                    engine?.setIconPack(packageName.ifEmpty { null }) == true
                }
            }
            if (applied == null || seq != applySeq) return@launch
            // A detached picker has nothing to publish; its replacement reads the engine state.
            if (scope?.isActive != true) return@launch
            if (applied) {
                value = packageName
            } else {
                Toast.makeText(context, R.string.app_icon_pack_apply_failed,
                        Toast.LENGTH_SHORT).show()
                refreshPacks()
            }
        }
        return false
    }

    private fun refreshPacks() {
        refreshJob?.cancel()
        refreshJob = scope?.launch {
            val startSeq = applySeq
            // Discovery parses appfilters in system_server; never wait for it on the UI thread.
            // Read behind the queued applies so an intermediate selection is never published.
            val (installed, selected) = applyLock.withLock {
                withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val installed = engine?.installedIconPacks.orEmpty().mapNotNull { packageName ->
                        try {
                            val app = pm.getApplicationInfo(packageName, 0)
                            Pack(packageName, app.loadLabel(pm).toString())
                        } catch (_: PackageManager.NameNotFoundException) {
                            null
                        }
                    }.sortedWith(compareBy<Pack> { it.label.lowercase() }.thenBy { it.packageName })
                    installed to engine?.iconPackPackage
                }
            }
            // A selection made since this read began was queued behind it: read again after it.
            if (startSeq != applySeq) {
                refreshPacks()
                return@launch
            }
            showPacks(listOf(systemDefault) + installed, selected)
            isEnabled = engine != null
        }
    }

    private fun showPacks(packs: List<Pack>, selected: String?) {
        entries = packs.map { it.label }.toTypedArray()
        entryValues = packs.map { it.packageName }.toTypedArray()
        // A selected pack that is no longer installed falls back to the system default.
        value = packs.firstOrNull { it.packageName == selected }?.packageName
                ?: systemDefault.packageName
        // The value may be unchanged while the entries are not, so refresh the summary.
        notifyChanged()
    }
}
