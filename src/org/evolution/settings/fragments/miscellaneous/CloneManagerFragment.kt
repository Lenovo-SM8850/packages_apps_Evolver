/*
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package org.evolution.settings.fragments.miscellaneous

import android.app.settings.SettingsEnums
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.android.settings.widget.scrollbar
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsSpace
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings > Apps > Cloned apps: one clone per app in the clone profile. */
class CloneManagerFragment : SettingsPreferenceFragment() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.clone_manager_title)
    }

    override fun getMetricsCategory() = SettingsEnums.CLONED_APPS

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ExpressiveTheme {
                CloneManagerScreen(context = requireContext())
            }
        }
    }
}

@Composable
private fun CloneManagerScreen(context: Context) {
    val pending by CloneManagerBackend.pending.collectAsState()
    val generation by CloneManagerBackend.generation.collectAsState()

    // Reload when returning from app info or the clone itself, where the clone may be deleted.
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Reload when an app is installed or removed while the page is open, since removing the
    // original also removes its clone.
    var packageChanges by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                packageChanges++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        context.registerReceiverAsUser(receiver, UserHandle.ALL, filter, null, null)
        onDispose { context.unregisterReceiver(receiver) }
    }

    var apps by remember { mutableStateOf<List<CloneableApp>?>(null) }
    var hasProfile by remember { mutableStateOf(false) }
    LaunchedEffect(generation, resumeCount, packageChanges) {
        val (loaded, profile) = withContext(Dispatchers.IO) {
            CloneManagerBackend.load(context) to CloneManagerBackend.hasCloneProfile(context)
        }
        hasProfile = profile
        apps = loaded
    }

    var query by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<CloneableApp?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val allApps = apps.orEmpty()
    val filtered = remember(query, allApps) {
        val q = query.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) allApps else allApps.filter {
            it.label.lowercase(Locale.getDefault()).contains(q) ||
                it.packageName.lowercase(Locale.getDefault()).contains(q)
        }
    }
    val clonedApps = filtered.filter { it.cloned }
    val availableApps = filtered.filter { !it.cloned }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.navigationBars,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = SettingsSpace.small1),
        ) {
            Spacer(modifier = Modifier.height(SettingsSpace.extraSmall4))

            AppPickerSearchField(query = query, onQueryChange = { query = it })

            Spacer(modifier = Modifier.height(SettingsSpace.extraSmall4))

            AppListAnimatedContent(
                isLoading = apps == null,
                isEmpty = filtered.isEmpty(),
                hasSearchQuery = query.isNotBlank(),
                modifier = Modifier.weight(1f),
                emptyContent = { hasSearchQuery ->
                    ExpressiveEmptyState(
                        icon = Icons.Rounded.ContentCopy,
                        title = stringResource(
                            if (hasSearchQuery) R.string.clone_manager_no_match
                            else R.string.clone_manager_no_apps
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            ) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(listState.scrollIndicatorState, Orientation.Vertical),
                    verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall1),
                ) {
                    listOf(
                        R.string.cloned_app_created_summary to clonedApps,
                        R.string.clone_manager_available_header to availableApps,
                    ).forEach { (header, section) ->
                        if (section.isEmpty()) return@forEach
                        item(key = "header-$header") {
                            CloneSectionHeader(stringResource(header))
                        }
                        itemsIndexed(section, key = { _, app -> app.packageName }) { index, app ->
                            CloneAppRow(
                                app = app,
                                pending = pending,
                                shapes = ListItemDefaults.segmentedShapes(
                                    index = index,
                                    count = section.size,
                                ),
                                onCreate = { CloneManagerBackend.create(context, app) },
                                onOpen = { CloneManagerBackend.open(context, app) },
                                onAddToHome = {
                                    if (!CloneManagerBackend.requestHomeShortcut(context, app)) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.clone_manager_error_shortcut, app.label),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                onAppInfo = {
                                    if (app.cloned) CloneManagerBackend.openAppInfo(context, app)
                                    else CloneManagerBackend.openOriginalAppInfo(context, app)
                                },
                                onDelete = { deleteTarget = app },
                            )
                        }
                    }
                    if (hasProfile && query.isBlank()) {
                        item(key = "delete-all") {
                            val deletingAll = pending?.operation == CloneOperation.DELETE_ALL
                            ExpressiveActionRow(
                                actions = listOf(
                                    ExpressiveAction(
                                        text = stringResource(
                                            if (deletingAll) R.string.clone_manager_deleting
                                            else R.string.clone_manager_delete_all
                                        ),
                                        icon = Icons.Rounded.DeleteSweep,
                                        enabled = pending == null,
                                        onClick = { confirmDeleteAll = true },
                                        tone = ExpressiveTone.Negative,
                                    ),
                                ),
                                modifier = Modifier.padding(top = SettingsSpace.extraSmall6),
                                inset = false,
                            )
                        }
                    }
                    if (query.isBlank()) {
                        item(key = "footer") { CloneScopeNotice() }
                    }
                    item { Spacer(modifier = Modifier.height(80.dp)) }
                }
            }
        }
    }

    deleteTarget?.let { app ->
        ExpressiveConfirmDialog(
            title = stringResource(R.string.clone_manager_delete_title, app.label),
            message = stringResource(R.string.clone_manager_delete_message),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            onConfirm = { CloneManagerBackend.delete(context, app) },
            onDismiss = { deleteTarget = null },
        )
    }

    if (confirmDeleteAll) {
        ExpressiveConfirmDialog(
            title = stringResource(R.string.clone_manager_delete_all_title),
            message = stringResource(R.string.clone_manager_delete_all_message),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            onConfirm = { CloneManagerBackend.deleteAll(context) },
            onDismiss = { confirmDeleteAll = false },
        )
    }
}

@Composable
private fun CloneSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SettingsSpace.small1,
                end = SettingsSpace.small1,
                top = SettingsSpace.extraSmall6,
                bottom = SettingsSpace.extraSmall2,
            )
            .semantics { heading() },
    )
}

/** What a clone shares with the original app and what it keeps apart. */
@Composable
private fun CloneScopeNotice() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SettingsSpace.small1, vertical = SettingsSpace.extraSmall6),
    ) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.height(SettingsSpace.extraSmall6))
        Column(verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4)) {
            listOf(
                R.string.clone_manager_shared_with_original,
                R.string.clone_manager_separate_per_clone,
                R.string.clone_manager_removed_with_original,
            ).forEach { text ->
                Text(
                    text = stringResource(text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// A cloned row's header (arrow, icon, text, buttons) sits in a fixed band at the top of the row, so
// expanding the action row below never moves it. The band matches the tallest header element, the
// 48dp button; the text column is 40dp (24dp title + 16dp status), hence the 4dp inset.
private val CloneHeaderHeight = 48.dp
private val CloneHeaderTextInset = 4.dp

/**
 * [cloneNumber] is the clone's 1-based number in the "package (n)" line; there is one clone per
 * app today.
 */
@Composable
private fun CloneAppRow(
    app: CloneableApp,
    pending: PendingClone?,
    shapes: ListItemShapes,
    onCreate: () -> Unit,
    onOpen: () -> Unit,
    onAddToHome: () -> Unit,
    onAppInfo: () -> Unit,
    onDelete: () -> Unit,
    cloneNumber: Int = 1,
) {
    val busy = pending?.packageName == app.packageName
    val locked = busy || pending?.operation == CloneOperation.DELETE_ALL
    val idle = pending == null
    var expanded by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val status = when {
        busy && pending?.operation == CloneOperation.CREATE ->
            stringResource(R.string.cloned_app_creation_summary)
        busy -> stringResource(R.string.clone_manager_deleting)
        app.cloned -> stringResource(R.string.clone_manager_clone_package, app.packageName, cloneNumber)
        else -> app.packageName
    }
    val headerBand = if (app.cloned) Modifier.heightIn(min = CloneHeaderHeight) else Modifier
    val expandLabel = stringResource(
        if (expanded) com.android.internal.R.string.expand_button_content_description_expanded
        else com.android.internal.R.string.expand_button_content_description_collapsed
    )
    val expandState = stringResource(
        if (expanded) com.android.internal.R.string.content_description_expanded
        else com.android.internal.R.string.content_description_collapsed
    )

    SegmentedListItem(
        // Available rows act only through their buttons.
        onClick = { if (app.cloned) expanded = !expanded },
        shapes = shapes,
        modifier = Modifier
            .fillMaxWidth()
            .insetFocusRing(shapes.shape)
            .heightIn(min = SettingsDimension.preferenceMinHeight)
            .semantics {
                if (app.cloned) {
                    stateDescription = expandState
                    onClick(label = expandLabel, action = null)
                }
            },
        enabled = !locked,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        verticalAlignment = if (app.cloned) Alignment.Top else Alignment.CenterVertically,
        contentPadding = ExpressiveRowPadding,
        leadingContent = {
            Row(
                modifier = headerBand,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (app.cloned) {
                    val arrowRotation by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                        label = "cloneExpandArrow",
                    )
                    Icon(
                        Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.rotate(arrowRotation),
                    )
                    Spacer(modifier = Modifier.width(SettingsSpace.extraSmall4))
                }
                Box(
                    modifier = if (app.cloneLabel != null) {
                        Modifier.semantics { contentDescription = app.cloneLabel }
                    } else Modifier,
                ) {
                    AppIconOrPlaceholder(
                        packageName = if (app.cloned) "${app.packageName}#clone" else app.packageName,
                        icon = if (app.cloned) app.cloneIcon ?: app.icon else app.icon,
                        sizeDp = APP_ICON_SIZE_CARD,
                    )
                }
            }
        },
        trailingContent = when {
            busy -> {
                {
                    Box(modifier = headerBand, contentAlignment = Alignment.Center) {
                        LoadingIndicator(modifier = Modifier.size(32.dp))
                    }
                }
            }
            !app.cloned -> {
                {
                    CloneTrailing(
                        icon = Icons.Rounded.Add,
                        actionText = stringResource(R.string.create),
                        actionEnabled = idle,
                        infoEnabled = !locked,
                        onAction = onCreate,
                        onAppInfo = onAppInfo,
                    )
                }
            }
            else -> {
                {
                    CloneTrailing(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        actionText = stringResource(R.string.launch_instant_app),
                        actionEnabled = !locked,
                        infoEnabled = !locked,
                        onAction = onOpen,
                        onAppInfo = onAppInfo,
                        showAction = app.cloneLaunchable,
                    )
                }
            }
        },
        supportingContent = {
            Column {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (app.cloned) {
                    ExpressiveAnimatedVisibility(visible = expanded) {
                        Column {
                            Spacer(modifier = Modifier.height(SettingsSpace.extraSmall4))
                            ExpressiveActionRow(
                                actions = listOf(
                                    ExpressiveAction(
                                        text = stringResource(R.string.clone_manager_add_to_home),
                                        icon = Icons.Rounded.AddToHomeScreen,
                                        enabled = idle && app.cloneLaunchable,
                                        onClick = onAddToHome,
                                    ),
                                    ExpressiveAction(
                                        text = stringResource(R.string.delete),
                                        icon = Icons.Rounded.Delete,
                                        enabled = idle,
                                        onClick = onDelete,
                                        tone = ExpressiveTone.Negative,
                                    ),
                                ),
                                inset = false,
                            )
                        }
                    }
                }
            }
        },
    ) {
        Text(
            text = app.label,
            style = MaterialTheme.typography.bodyLargeEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (app.cloned) Modifier.padding(top = CloneHeaderTextInset) else Modifier,
        )
    }
}

/** App info button plus a tonal action button ("Create" / "Open"), as at the end of every row. */
@Composable
private fun CloneTrailing(
    icon: ImageVector,
    actionText: String,
    actionEnabled: Boolean,
    infoEnabled: Boolean,
    onAction: () -> Unit,
    onAppInfo: () -> Unit,
    showAction: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onAppInfo,
            enabled = infoEnabled,
        ) {
            Icon(
                Icons.Rounded.Info,
                contentDescription = stringResource(R.string.application_info_label),
            )
        }
        if (showAction) {
            FilledTonalButton(
                onClick = onAction,
                enabled = actionEnabled,
                shapes = expressiveButtonShapes(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                )
                Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(ButtonDefaults.MinHeight)))
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}
