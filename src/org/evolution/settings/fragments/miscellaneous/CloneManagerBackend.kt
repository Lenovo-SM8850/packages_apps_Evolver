/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.evolution.settings.fragments.miscellaneous

import android.app.ActivityManager
import android.app.AppGlobals
import android.content.Context
import android.content.Intent
import android.content.pm.IPackageDeleteObserver
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import com.android.settings.R
import com.android.settings.spa.SpaActivity.Companion.startSpaActivity
import com.android.settings.spa.app.appinfo.AppInfoSettingsProvider
import com.android.settingslib.applications.AppUtils
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One cloneable app of the current user and the state of its clone. */
data class CloneableApp(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val cloned: Boolean,
    /** The app icon with the clone profile badge, when cloned. */
    val cloneIcon: Drawable?,
    /** The label with the clone profile badge label, for accessibility. */
    val cloneLabel: String?,
    val cloneLaunchable: Boolean,
)

enum class CloneOperation { CREATE, DELETE, DELETE_ALL }

/** [packageName] is empty for an operation on the whole clone profile. */
data class PendingClone(val packageName: String, val operation: CloneOperation)

/**
 * Creates, opens and deletes app clones in the single clone profile of the current user.
 *
 * Operations run one at a time in a process scope, so leaving the screen does not abandon a
 * half-finished clone, and the screen shows the running operation again when it is reopened.
 * A clone profile created by a failed operation is removed again; an existing profile and the
 * other apps in it are only touched by an explicit delete of one clone or of all clones.
 */
object CloneManagerBackend {
    private const val TAG = "CloneManager"
    private const val CLONE_PROFILE_NAME = "cloneUser"
    private const val DELETE_TIMEOUT_MS = 60_000L
    private const val SHORTCUT_ID_PREFIX = "clone:"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _pending = MutableStateFlow<PendingClone?>(null)
    /** The operation that is running, or null. */
    val pending: StateFlow<PendingClone?> = _pending.asStateFlow()

    private val _generation = MutableStateFlow(0)
    /** Changes after every finished operation, so lists can reload. */
    val generation: StateFlow<Int> = _generation.asStateFlow()

    private enum class Failure { RESTRICTED, LIMIT, STORAGE, FAILED }

    /** The clone profile of the context user, or null when it has none. */
    fun cloneUser(context: Context): UserHandle? {
        val um = context.getSystemService(UserManager::class.java) ?: return null
        return um.getProfiles(context.userId)
            .firstOrNull { it.id != context.userId && it.isCloneProfile }
            ?.userHandle
    }

    /** Whether the context user has a clone profile, which may hold no app. */
    fun hasCloneProfile(context: Context): Boolean = cloneUser(context) != null

    /** Installed apps of the context user that can be cloned, with the state of their clone. */
    fun load(context: Context): List<CloneableApp> {
        val pm = context.packageManager
        val cloneable = AppUtils.getCloneableAppList(context).toSet()

        val cloneUser = cloneUser(context)
        val clonedPackages = cloneUser?.let { user ->
            pm.getInstalledPackagesAsUser(0, user.identifier).mapTo(HashSet()) { it.packageName }
        } ?: emptySet()
        val clonePm = cloneUser?.let {
            runCatching { context.createContextAsUser(it, 0).packageManager }.getOrNull()
        }

        return cloneable
            .mapNotNull { packageName ->
                val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
                    ?: return@mapNotNull null
                val label = info.loadLabel(pm).toString()
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                val cloned = cloneUser != null && packageName in clonedPackages
                val badgeUser = cloneUser.takeIf { cloned }
                CloneableApp(
                    packageName = packageName,
                    label = label,
                    icon = icon,
                    cloned = cloned,
                    cloneIcon = if (badgeUser != null && icon != null) {
                        runCatching { pm.getUserBadgedIcon(icon, badgeUser) }.getOrNull()
                    } else null,
                    cloneLabel = badgeUser?.let { pm.getUserBadgedLabel(label, it).toString() },
                    cloneLaunchable = cloned &&
                        clonePm?.getLaunchIntentForPackage(packageName) != null,
                )
            }
            .sortedWith(
                compareBy<CloneableApp> { !it.cloned }
                    .thenBy { it.label.lowercase(Locale.getDefault()) }
            )
    }

    /** Clones [app] into the clone profile, creating the profile when there is none. */
    fun create(context: Context, app: CloneableApp) =
        launchOperation(context, PendingClone(app.packageName, CloneOperation.CREATE)) { appContext ->
            val failure = installClone(appContext, app.packageName)
            toast(
                appContext,
                when (failure) {
                    null -> appContext.getString(R.string.cloned_app_created_toast_summary, app.label)
                    Failure.RESTRICTED -> appContext.getString(R.string.clone_manager_error_restricted)
                    Failure.LIMIT -> appContext.getString(R.string.clone_manager_error_limit)
                    Failure.STORAGE -> appContext.getString(R.string.clone_manager_error_storage)
                    Failure.FAILED ->
                        appContext.getString(R.string.clone_manager_error_create, app.label)
                },
            )
        }

    /** Uninstalls the clone of [app] from the clone profile only. */
    fun delete(context: Context, app: CloneableApp) =
        launchOperation(context, PendingClone(app.packageName, CloneOperation.DELETE)) { appContext ->
            if (deleteClone(appContext, app.packageName)) {
                disableHomeShortcut(appContext, app.packageName)
            } else {
                toast(appContext, appContext.getString(R.string.clone_manager_error_delete, app.label))
            }
        }

    /** Starts the launcher activity of the clone of [app]. */
    fun open(context: Context, app: CloneableApp) = open(context, app.packageName, app.label)

    /** Starts the launcher activity of the clone of [packageName], named [label] in errors. */
    fun open(context: Context, packageName: String, label: String) {
        val appContext = context.applicationContext
        scope.launch {
            val opened = runCatching {
                val user = cloneUser(appContext) ?: return@runCatching false
                if (!ensureRunning(appContext, user)) return@runCatching false
                val intent = appContext.createContextAsUser(user, 0).packageManager
                    .getLaunchIntentForPackage(packageName) ?: return@runCatching false
                appContext.startActivityAsUser(
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    user,
                )
                true
            }.onFailure { Log.w(TAG, "Failed to open clone of $packageName", it) }
                .getOrDefault(false)
            if (!opened) {
                toast(appContext, appContext.getString(R.string.clone_manager_error_open, label))
            }
        }
    }

    /** Id of the pinned home screen shortcut that opens the clone of [packageName]. */
    fun shortcutId(packageName: String) = "$SHORTCUT_ID_PREFIX$packageName"

    /**
     * Asks the launcher to pin a shortcut that opens the clone of [app] to the home screen.
     * Returns false when the launcher cannot pin shortcuts or the request is rejected.
     */
    fun requestHomeShortcut(context: Context, app: CloneableApp): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        return try {
            val id = shortcutId(app.packageName)
            val size = maxOf(sm.iconMaxWidth, sm.iconMaxHeight)
            val drawable = app.cloneIcon ?: app.icon ?: return false
            val info = ShortcutInfo.Builder(context, id)
                .setShortLabel(app.label)
                .setLongLabel(app.cloneLabel ?: app.label)
                .setIcon(Icon.createWithBitmap(drawable.toBitmap(size, size)))
                .setIntent(
                    Intent(context, CloneShortcutActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(CloneShortcutActivity.EXTRA_PACKAGE, app.packageName)
                )
                .build()
            val disabled = sm.pinnedShortcuts.any { it.id == id && !it.isEnabled }
            if (disabled) {
                sm.enableShortcuts(listOf(id))
                sm.updateShortcuts(listOf(info))
            }
            sm.requestPinShortcut(info, null)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Failed to request home shortcut for ${app.packageName}", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Failed to request home shortcut for ${app.packageName}", e)
            false
        }
    }

    /** Whether the clone profile exists and has [packageName] installed. */
    fun isCloneInstalled(context: Context, packageName: String): Boolean {
        val user = cloneUser(context) ?: return false
        return runCatching {
            context.createContextAsUser(user, 0).packageManager.getApplicationInfo(packageName, 0)
        }.isSuccess
    }

    /** Disables the pinned home screen shortcut of the clone of [packageName]. */
    fun disableHomeShortcut(context: Context, packageName: String) {
        runCatching {
            context.getSystemService(ShortcutManager::class.java)
                ?.disableShortcuts(listOf(shortcutId(packageName)))
        }.onFailure { Log.w(TAG, "Failed to disable home shortcut of $packageName", it) }
    }

    private fun disableAllHomeShortcuts(context: Context) {
        runCatching {
            val sm = context.getSystemService(ShortcutManager::class.java) ?: return@runCatching
            val ids = sm.getShortcuts(ShortcutManager.FLAG_MATCH_PINNED)
                .map { it.id }
                .filter { it.startsWith(SHORTCUT_ID_PREFIX) }
            if (ids.isNotEmpty()) sm.disableShortcuts(ids)
        }.onFailure { Log.w(TAG, "Failed to disable home shortcuts", it) }
    }

    /** Opens the app info page of the clone of [app]. */
    fun openAppInfo(context: Context, app: CloneableApp) {
        val user = cloneUser(context) ?: return
        context.startSpaActivity(AppInfoSettingsProvider.getRoute(app.packageName, user.identifier))
    }

    /** Opens the app info page of the original [app]. */
    fun openOriginalAppInfo(context: Context, app: CloneableApp) {
        context.startSpaActivity(AppInfoSettingsProvider.getRoute(app.packageName, context.userId))
    }

    /** Removes the clone profile with every clone and its data. */
    fun deleteAll(context: Context) =
        launchOperation(context, PendingClone("", CloneOperation.DELETE_ALL)) { appContext ->
            val removed = runCatching {
                val um = appContext.getSystemService(UserManager::class.java)
                val user = cloneUser(appContext)
                user == null || um?.removeUser(user) == true
            }.onFailure { Log.w(TAG, "Failed to remove clone profile", it) }
                .getOrDefault(false)
            if (removed) {
                disableAllHomeShortcuts(appContext)
            } else {
                toast(appContext, appContext.getString(R.string.delete_all_app_clones_failure))
            }
        }

    private fun launchOperation(
        context: Context,
        operation: PendingClone,
        block: suspend (Context) -> Unit,
    ): Boolean {
        if (!_pending.compareAndSet(null, operation)) return false
        val appContext = context.applicationContext
        scope.launch {
            try {
                block(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "Clone ${operation.operation} failed for ${operation.packageName}", e)
            } finally {
                _pending.value = null
                _generation.value++
            }
        }
        return true
    }

    private fun installClone(context: Context, packageName: String): Failure? {
        val um = context.getSystemService(UserManager::class.java) ?: return Failure.FAILED
        if (um.hasUserRestriction(UserManager.DISALLOW_ADD_CLONE_PROFILE)) {
            return Failure.RESTRICTED
        }
        val existing = cloneUser(context)
        val created = existing == null
        val user: UserHandle
        if (existing != null) {
            user = existing
        } else {
            if (!um.canAddMoreProfilesToUser(UserManager.USER_TYPE_PROFILE_CLONE, context.userId)) {
                return Failure.LIMIT
            }
            val newUser = try {
                um.createProfile(CLONE_PROFILE_NAME, UserManager.USER_TYPE_PROFILE_CLONE, emptySet())
            } catch (e: UserManager.UserOperationException) {
                Log.w(TAG, "Failed to create clone profile", e)
                return when (e.userOperationResult) {
                    UserManager.USER_OPERATION_ERROR_LOW_STORAGE -> Failure.STORAGE
                    UserManager.USER_OPERATION_ERROR_MAX_USERS -> Failure.LIMIT
                    else -> Failure.FAILED
                }
            }
            user = newUser ?: return Failure.FAILED
        }

        val result = if (ensureRunning(context, user)) {
            try {
                AppGlobals.getPackageManager().installExistingPackageAsUser(
                    packageName,
                    user.identifier,
                    PackageManager.INSTALL_ALL_WHITELIST_RESTRICTED_PERMISSIONS,
                    PackageManager.INSTALL_REASON_USER,
                    null,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to install $packageName in user ${user.identifier}", e)
                PackageManager.INSTALL_FAILED_INTERNAL_ERROR
            }
        } else {
            PackageManager.INSTALL_FAILED_INTERNAL_ERROR
        }
        if (result == PackageManager.INSTALL_SUCCEEDED) return null

        Log.w(TAG, "Installing $packageName in user ${user.identifier} returned $result")
        if (created && !um.removeUser(user)) {
            Log.w(TAG, "Failed to remove clone profile ${user.identifier}")
        }
        return if (result == PackageManager.INSTALL_FAILED_USER_RESTRICTED) {
            Failure.RESTRICTED
        } else {
            Failure.FAILED
        }
    }

    private suspend fun deleteClone(context: Context, packageName: String): Boolean {
        val user = cloneUser(context) ?: return false
        val result = CompletableDeferred<Int>()
        context.packageManager.deletePackageAsUser(
            packageName,
            object : IPackageDeleteObserver.Stub() {
                override fun packageDeleted(name: String?, returnCode: Int) {
                    result.complete(returnCode)
                }
            },
            0,
            user.identifier,
        )
        val code = withTimeoutOrNull(DELETE_TIMEOUT_MS) { result.await() }
        if (code != PackageManager.DELETE_SUCCEEDED) {
            Log.w(TAG, "Deleting $packageName from user ${user.identifier} returned $code")
            return false
        }
        return true
    }

    private fun ensureRunning(context: Context, user: UserHandle): Boolean {
        val um = context.getSystemService(UserManager::class.java) ?: return false
        if (um.isUserRunning(user)) return true
        return runCatching {
            context.getSystemService(ActivityManager::class.java)?.startProfile(user) == true
        }.onFailure { Log.w(TAG, "Failed to start clone profile ${user.identifier}", it) }
            .getOrDefault(false)
    }

    private suspend fun toast(context: Context, text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
}
