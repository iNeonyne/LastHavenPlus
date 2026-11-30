package com.neonyne.lasthavenlauncher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SettingsDestination(
  val key: String,
  val titleRes: Int,
  val iconRes: Int,
) {
  APPEARANCE("appearance", R.string.settings_nav_appearance, R.drawable.ic_settings_info),
  ADDON_PREFERENCES("addons", R.string.settings_nav_addon_preferences, R.drawable.ic_settings_game),
  STORAGE_DATA("storage", R.string.settings_nav_storage_data, R.drawable.ic_settings_network),
  ADVANCED("advanced", R.string.settings_nav_advanced, R.drawable.ic_settings_info);

  companion object {
    fun fromKey(key: String): SettingsDestination =
      when (key) {
        "performance",
        "gaming" -> ADVANCED
        else -> entries.firstOrNull { it.key == key } ?: APPEARANCE
      }
  }
}

@Composable
fun SettingsScreen(
  usageMeter: AppUsageMeter,
  isCheckingUpdate: Boolean,
  gameUrl: String,
  themeId: String = LauncherThemes.DEFAULT_THEME,
  accentId: String = LauncherThemes.DEFAULT_ACCENT,
  onThemeChange: (String) -> Unit = {},
  onAccentChange: (String) -> Unit = {},
  selectedCategory: String = "appearance",
  onSelectedCategoryChange: (String) -> Unit = {},
  onOpenAddonManager: () -> Unit = {},
  hapticsEnabled: Boolean = true,
  onHapticsEnabledChange: (Boolean) -> Unit = {},
  reduceMotion: Boolean = false,
  onReduceMotionChange: (Boolean) -> Unit = {},
  confirmAddonEnable: Boolean = true,
  onConfirmAddonEnableChange: (Boolean) -> Unit = {},
  keepScreenAwake: Boolean = true,
  onKeepScreenAwakeChange: (Boolean) -> Unit = {},
  onGameUrlChange: (String) -> Unit,
  onBack: () -> Unit,
  onOpenDiagnostics: () -> Unit,
  onOpenUpdates: () -> Unit,
  onCheckUpdates: () -> Unit,
  onExportSettings: () -> Unit = {},
  onImportSettings: () -> Unit = {},
  settingsBackupStatus: String? = null,
  onBackupStatusConsumed: () -> Unit = {},
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val activityStarted = rememberLifecycleStarted(context as? LifecycleOwner)
  val networkTimeLocale = LocalConfiguration.current.locales[0]
  var selectedDestination by remember {
    mutableStateOf(SettingsDestination.fromKey(selectedCategory))
  }
  var searchQuery by remember { mutableStateOf("") }
  var serverMenuExpanded by remember { mutableStateOf(false) }
  var pendingServerUrl by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(selectedCategory) {
    selectedDestination = SettingsDestination.fromKey(selectedCategory)
  }
  var networkSnapshot by remember { mutableStateOf<NetworkUsageSnapshot?>(null) }
  var lastNetworkUpdate by remember { mutableStateOf<Long?>(null) }
  var refreshingNetwork by remember { mutableStateOf(false) }
  var cacheBytes by remember { mutableStateOf<Long?>(null) }
  var addonBytes by remember { mutableStateOf<Long?>(null) }
  var refreshingStorage by remember { mutableStateOf(false) }
  var showClearCacheConfirmation by remember { mutableStateOf(false) }
  var clearingCache by remember { mutableStateOf(false) }
  var cacheCleared by remember { mutableStateOf(false) }
  var heapSnapshot by remember { mutableStateOf(readHeapSnapshot()) }

  val refreshStorage: suspend () -> Unit = {
    refreshingStorage = true
    val sizes =
      withContext(Dispatchers.IO) {
        val cacheSize = context.cacheDir.directorySizeBytes()
        val addonSize = java.io.File(context.filesDir, "addons").directorySizeBytes()
        cacheSize to addonSize
      }
    cacheBytes = sizes.first
    addonBytes = sizes.second
    refreshingStorage = false
  }

  LaunchedEffect(selectedDestination, usageMeter, activityStarted) {
    if (selectedDestination == SettingsDestination.STORAGE_DATA && activityStarted) {
      refreshStorage()
      while (true) {
        refreshingNetwork = true
        val nextSnapshot =
          withContext(Dispatchers.IO) {
            runCatching { usageMeter.networkSnapshot() }.getOrNull()
          }
        if (nextSnapshot != null) {
          networkSnapshot = nextSnapshot
          lastNetworkUpdate = System.currentTimeMillis()
        }
        refreshingNetwork = false
        delay(5_000L)
      }
    }
  }

  SettingsNavigationFrame(
    selected = selectedDestination,
    searchQuery = searchQuery,
    onSearchQueryChange = { searchQuery = it },
    onSelect = {
      selectedDestination = it
      onSelectedCategoryChange(it.key)
    },
    onBack = onBack,
  ) {
    when (selectedDestination) {
      SettingsDestination.APPEARANCE -> {
        PageSection(title = stringResource(R.string.settings_theme_section)) {
          Text(
            stringResource(R.string.settings_theme_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          LauncherThemes.themes.forEach { theme ->
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clickable { onThemeChange(theme.id) }
                  .padding(vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                modifier = Modifier.size(34.dp),
                color = theme.accent,
                shape = MaterialTheme.shapes.small,
              ) {}
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  theme.name,
                  color = LocalLauncherPalette.current.textPrimary,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  theme.description,
                  color = LocalLauncherPalette.current.textSecondary,
                  style = MaterialTheme.typography.bodySmall,
                )
              }
              if (themeId == theme.id) {
                Text(
                  stringResource(R.string.settings_theme_selected),
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
        PageSection(title = stringResource(R.string.settings_accent_section)) {
          Text(
            stringResource(R.string.settings_accent_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          LauncherThemes.accents.forEach { accent ->
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clickable { onAccentChange(accent.id) }
                  .padding(vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                modifier = Modifier.size(26.dp),
                color =
                  if (accent.id == LauncherThemes.DEFAULT_ACCENT) {
                    LocalLauncherPalette.current.accent
                  } else if (LocalLauncherPalette.current.isLight) accent.lightColor
                  else accent.color,
                shape = MaterialTheme.shapes.small,
              ) {}
              Text(
                accent.name,
                modifier = Modifier.weight(1f),
                color = LocalLauncherPalette.current.textPrimary,
              )
              if (accentId == accent.id) {
                Text(
                  stringResource(R.string.settings_theme_selected),
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
        PageSection(title = stringResource(R.string.settings_nav_appearance)) {
          PreferenceSwitch(
            title = stringResource(R.string.settings_haptics),
            hint = stringResource(R.string.settings_haptics_hint),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange,
          )
          PreferenceSwitch(
            title = stringResource(R.string.settings_reduce_motion),
            hint = stringResource(R.string.settings_reduce_motion_hint),
            checked = reduceMotion,
            onCheckedChange = onReduceMotionChange,
          )
        }
      }

      SettingsDestination.ADDON_PREFERENCES -> {
        PageSection(title = stringResource(R.string.settings_nav_addon_preferences)) {
          PreferenceSwitch(
            title = stringResource(R.string.settings_addon_confirm_enable),
            hint = stringResource(R.string.settings_addon_confirm_enable_hint),
            checked = confirmAddonEnable,
            onCheckedChange = onConfirmAddonEnableChange,
          )
          OutlinedButton(onClick = onOpenAddonManager, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_manage_addons))
          }
        }
      }

      SettingsDestination.STORAGE_DATA -> {
        PageSection(title = stringResource(R.string.settings_storage_section)) {
          InfoLine(
            stringResource(R.string.settings_cache_size),
            cacheBytes?.let(::formatBytes) ?: stringResource(R.string.settings_value_not_available),
          )
          InfoLine(
            stringResource(R.string.settings_addon_storage_size),
            addonBytes?.let(::formatBytes) ?: stringResource(R.string.settings_value_not_available),
          )
          if (refreshingStorage || refreshingNetwork) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }
          OutlinedButton(
            onClick = { scope.launch { refreshStorage() } },
            modifier = Modifier.fillMaxWidth(),
            enabled = !refreshingStorage,
          ) {
            Text(stringResource(R.string.action_refresh))
          }
          OutlinedButton(
            onClick = { showClearCacheConfirmation = true },
            enabled = !clearingCache,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(stringResource(R.string.settings_clear_cache))
          }
          if (cacheCleared) {
            Text(
              stringResource(R.string.settings_clear_cache_done),
              color = LocalLauncherPalette.current.accent,
            )
          }
          Text(
            stringResource(R.string.settings_clear_cache_confirm_message),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
        }
        PageSection(title = stringResource(R.string.settings_network_this_session)) {
          InfoLine(
            stringResource(R.string.settings_received_this_session),
            networkSnapshot?.receivedThisSessionBytes?.let(::formatBytes)
              ?: stringResource(R.string.settings_value_not_available),
          )
          InfoLine(
            stringResource(R.string.settings_sent_this_session),
            networkSnapshot?.sentThisSessionBytes?.let(::formatBytes)
              ?: stringResource(R.string.settings_value_not_available),
          )
        }
        PageSection(title = stringResource(R.string.settings_network_tracked_period)) {
          InfoLine(
            stringResource(R.string.settings_network_tracked_received),
            networkSnapshot?.receivedTrackedTotalBytes?.let(::formatBytes)
              ?: stringResource(R.string.settings_value_not_available),
          )
          InfoLine(
            stringResource(R.string.settings_network_tracked_sent),
            networkSnapshot?.sentTrackedTotalBytes?.let(::formatBytes)
              ?: stringResource(R.string.settings_value_not_available),
          )
          Text(
            stringResource(R.string.settings_network_auto_refresh),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          Text(
            stringResource(R.string.settings_network_tracked_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          val updatedAt = lastNetworkUpdate
          if (updatedAt != null) {
            Text(
              stringResource(
                R.string.settings_network_last_updated,
                java.text
                  .SimpleDateFormat("HH:mm:ss", networkTimeLocale)
                  .format(java.util.Date(updatedAt)),
              ),
              color = LocalLauncherPalette.current.textSecondary,
              style = MaterialTheme.typography.labelSmall,
            )
          } else if (refreshingNetwork) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }
        }
      }

      SettingsDestination.ADVANCED -> {
        PageSection(title = stringResource(R.string.settings_nav_performance)) {
          InfoLine(
            stringResource(R.string.settings_performance_memory),
            stringResource(
              R.string.settings_performance_memory_value,
              formatBytes(heapSnapshot.usedBytes),
              formatBytes(heapSnapshot.allocatedBytes),
            ),
          )
          Text(
            stringResource(R.string.settings_performance_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          Text(
            stringResource(R.string.settings_game_engine),
            color = LocalLauncherPalette.current.textSecondary,
          )
          OutlinedButton(
            onClick = { heapSnapshot = readHeapSnapshot() },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(stringResource(R.string.settings_performance_refresh))
          }
        }
        PageSection(title = stringResource(R.string.settings_nav_gaming_mode)) {
          PreferenceSwitch(
            title = stringResource(R.string.settings_keep_screen_awake),
            hint = stringResource(R.string.settings_keep_screen_awake_hint),
            checked = keepScreenAwake,
            onCheckedChange = onKeepScreenAwakeChange,
          )
        }
        PageSection(title = stringResource(R.string.settings_game_server_section)) {
          Text(
            stringResource(R.string.settings_game_server_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          Box {
            OutlinedButton(
              onClick = { serverMenuExpanded = true },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                if (gameUrl == ALTERNATE_GAME_URL) {
                  stringResource(R.string.settings_game_server_alternate)
                } else stringResource(R.string.settings_game_server_default),
              )
            }
            DropdownMenu(
              expanded = serverMenuExpanded,
              onDismissRequest = { serverMenuExpanded = false },
            ) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_game_server_default)) },
                onClick = {
                  serverMenuExpanded = false
                  pendingServerUrl = DEFAULT_GAME_URL
                },
                enabled = gameUrl != DEFAULT_GAME_URL,
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_game_server_alternate)) },
                onClick = {
                  serverMenuExpanded = false
                  pendingServerUrl = ALTERNATE_GAME_URL
                },
                enabled = gameUrl != ALTERNATE_GAME_URL,
              )
            }
          }
        }
        PageSection(title = stringResource(R.string.settings_backup_section)) {
          Text(
            stringResource(R.string.settings_backup_hint),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall)) {
            OutlinedButton(onClick = onExportSettings) {
              Text(stringResource(R.string.settings_backup_export))
            }
            OutlinedButton(onClick = onImportSettings) {
              Text(stringResource(R.string.settings_backup_import))
            }
          }
          settingsBackupStatus?.let { status ->
            Text(status, color = DesignTokens.textSecondary)
            LaunchedEffect(status) {
              delay(5_000L)
              onBackupStatusConsumed()
            }
          }
        }
        PageSection(title = stringResource(R.string.settings_application_section)) {
          Text(
            stringResource(R.string.app_name),
            color = LocalLauncherPalette.current.textPrimary,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            stringResource(R.string.settings_game_engine),
            color = LocalLauncherPalette.current.textSecondary,
          )
          Text(
            stringResource(R.string.settings_passkeys_unavailable),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedButton(
            onClick = onCheckUpdates,
            enabled = !isCheckingUpdate,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              if (isCheckingUpdate) stringResource(R.string.settings_checking_updates)
              else stringResource(R.string.settings_check_updates),
            )
          }
          TextButton(onClick = onOpenUpdates) {
            Text(stringResource(R.string.settings_update_details))
          }
          TextButton(onClick = onOpenDiagnostics) {
            Text(stringResource(R.string.settings_open_diagnostics))
          }
        }
      }
    }
  }

  pendingServerUrl?.let { selectedUrl ->
    androidx.compose.material3.AlertDialog(
      onDismissRequest = { pendingServerUrl = null },
      title = { Text(stringResource(R.string.settings_server_change_title)) },
      text = { Text(stringResource(R.string.settings_server_change_message)) },
      confirmButton = {
        TextButton(
          onClick = {
            pendingServerUrl = null
            onGameUrlChange(selectedUrl)
          },
        ) {
          Text(stringResource(R.string.settings_server_change_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingServerUrl = null }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  if (showClearCacheConfirmation) {
    androidx.compose.material3.AlertDialog(
      onDismissRequest = { showClearCacheConfirmation = false },
      title = { Text(stringResource(R.string.settings_clear_cache_confirm_title)) },
      text = { Text(stringResource(R.string.settings_clear_cache_confirm_message)) },
      confirmButton = {
        TextButton(
          onClick = {
            showClearCacheConfirmation = false
            clearingCache = true
            cacheCleared = false
            scope.launch {
              val cleared =
                withContext(Dispatchers.IO) {
                  runCatching {
                      context.cacheDir.deleteRecursively()
                      context.cacheDir.mkdirs()
                    }
                    .getOrDefault(false)
                }
              clearingCache = false
              cacheCleared = cleared
              refreshStorage()
            }
          },
        ) {
          Text(stringResource(R.string.settings_clear_cache))
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearCacheConfirmation = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }
}

private data class HeapSnapshot(val usedBytes: Long, val allocatedBytes: Long)

private fun readHeapSnapshot(): HeapSnapshot {
  val runtime = Runtime.getRuntime()
  return HeapSnapshot(
    usedBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L),
    allocatedBytes = runtime.totalMemory().coerceAtLeast(0L),
  )
}

private fun java.io.File.directorySizeBytes(): Long =
  if (!exists()) 0L else walkTopDown().filter { it.isFile }.sumOf { it.length() }

@Composable
private fun PreferenceSwitch(
  title: String,
  hint: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(
        title,
        color = LocalLauncherPalette.current.textPrimary,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        hint,
        color = LocalLauncherPalette.current.textSecondary,
        style = MaterialTheme.typography.bodySmall,
      )
    }
    androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

private data class SettingsSearchEntry(
  val destination: SettingsDestination,
  val title: String,
  val keywords: String,
)

private fun Modifier.addSubtleTexture(accent: Color): Modifier = drawBehind {
  val lineColor = accent.copy(alpha = 0.035f)
  val lineSpacing = 36.dp.toPx()
  var startX = 0f
  while (startX < size.width + size.height) {
    drawLine(
      color = lineColor,
      start = Offset(startX, 0f),
      end = Offset(startX - size.height, size.height),
      strokeWidth = 1.dp.toPx(),
    )
    startX += lineSpacing
  }
}

@Composable
private fun SettingsNavigationFrame(
  selected: SettingsDestination,
  searchQuery: String,
  onSearchQueryChange: (String) -> Unit,
  onSelect: (SettingsDestination) -> Unit,
  onBack: () -> Unit,
  content: @Composable () -> Unit,
) {
  val palette = LocalLauncherPalette.current
  BoxWithConstraints(
    modifier =
      Modifier.fillMaxSize()
        .background(Brush.verticalGradient(palette.homeGradient()))
        .addSubtleTexture(palette.accent)
        .padding(12.dp),
  ) {
    val railWidth =
      when {
        maxWidth < 480.dp -> 112.dp
        maxWidth < 680.dp -> 148.dp
        else -> 184.dp
      }
    Row(
      modifier = Modifier.fillMaxSize(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Column(
        modifier =
          Modifier.weight(1f)
            .fillMaxHeight()
            .clip(MaterialTheme.shapes.large)
            .background(
              Brush.verticalGradient(
                listOf(
                  palette.panelBright.copy(alpha = 0.28f),
                  palette.panel.copy(alpha = 0.88f),
                ),
              ),
            )
            .border(
              BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
              MaterialTheme.shapes.large,
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text(
          stringResource(selected.titleRes),
          color = palette.textPrimary,
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Column(
          modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          content()
        }
      }
      Surface(
        modifier = Modifier.width(railWidth).fillMaxHeight(),
        color = palette.panel,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.34f)),
      ) {
        Column(
          modifier = Modifier.fillMaxSize().padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(
              stringResource(R.string.settings_title),
              color = palette.textPrimary,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              stringResource(R.string.settings_brand_mark),
              color = palette.accent,
              style = MaterialTheme.typography.labelSmall,
            )
          }
          OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.settings_search)) },
          )
          Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (searchQuery.isBlank()) {
              SettingsDestination.entries.forEach { destination ->
                val isSelected = destination == selected
                Row(
                  modifier =
                    Modifier.fillMaxWidth()
                      .clip(MaterialTheme.shapes.medium)
                      .background(
                        if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                        else Color.Transparent,
                      )
                      .clickable { onSelect(destination) }
                      .semantics { this.selected = isSelected }
                      .padding(horizontal = 8.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    painter = painterResource(destination.iconRes),
                    contentDescription = null,
                    tint =
                      if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                      else palette.textSecondary,
                    modifier = Modifier.width(18.dp),
                  )
                  Text(
                    stringResource(destination.titleRes),
                    color =
                      if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                      else palette.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                  )
                }
              }
            } else {
              val query = searchQuery.trim().lowercase()
              val results =
                listOf(
                    SettingsSearchEntry(
                      SettingsDestination.APPEARANCE,
                      stringResource(R.string.settings_theme_section),
                      "theme appearance look",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.APPEARANCE,
                      stringResource(R.string.settings_accent_section),
                      "accent custom colour color",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.APPEARANCE,
                      stringResource(R.string.settings_reduce_motion),
                      "motion animation transition",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.APPEARANCE,
                      stringResource(R.string.settings_haptics),
                      "haptic vibration feedback",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_performance_memory),
                      "memory heap runtime performance",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADDON_PREFERENCES,
                      stringResource(R.string.settings_addon_confirm_enable),
                      "addon enable confirm security",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADDON_PREFERENCES,
                      stringResource(R.string.settings_manage_addons),
                      "addon manager import export remove",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.STORAGE_DATA,
                      stringResource(R.string.settings_cache_size),
                      "cache temporary storage clear",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.STORAGE_DATA,
                      stringResource(R.string.settings_addon_storage_size),
                      "addon library files size",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.STORAGE_DATA,
                      stringResource(R.string.settings_network_section),
                      "network traffic data usage upload download",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_keep_screen_awake),
                      "screen awake sleep gaming",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_game_server_section),
                      "server url endpoint default alternate",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_backup_section),
                      "backup restore export import settings preferences",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_check_updates),
                      "update version",
                    ),
                    SettingsSearchEntry(
                      SettingsDestination.ADVANCED,
                      stringResource(R.string.settings_open_diagnostics),
                      "diagnostics logs troubleshooting",
                    ),
                  )
                  .filter { "${it.title} ${it.keywords}".lowercase().contains(query) }
              if (results.isEmpty()) {
                Text(
                  stringResource(R.string.settings_search_no_results),
                  color = palette.textSecondary,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(8.dp),
                )
              } else {
                results.forEach { result ->
                  TextButton(
                    onClick = {
                      onSelect(result.destination)
                      onSearchQueryChange("")
                    },
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Text(
                      result.title,
                      color = palette.textPrimary,
                      maxLines = 2,
                    )
                  }
                }
              }
            }
          }
          Box(
            modifier =
              Modifier.fillMaxWidth().height(1.dp).background(palette.accent.copy(alpha = 0.22f)),
          )
          TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_back))
          }
        }
      }
    }
  }
}

@Composable
internal fun DiagnosticsScreen(
  context: Context,
  connectionBusy: Boolean,
  connectionResult: ConnectionCheck?,
  onCheckConnection: () -> Unit,
  onBack: () -> Unit,
  workerDiagnosticsController: AddonBridgeController? = null,
) {
  val scope = rememberCoroutineScope()
  val activityStarted = rememberLifecycleStarted(context as? LifecycleOwner)
  var sharing by remember { mutableStateOf(false) }
  var confirmClearLogs by remember { mutableStateOf(false) }
  val log = remember(context.applicationContext) { DiagnosticsLog(context.applicationContext) }
  var state by
    remember(log) {
      mutableStateOf<DiagnosticsState>(DiagnosticsState.Loading(DiagnosticsAction.READ))
    }
  var lastUpdatedAt by remember(log) { mutableStateOf<Long?>(null) }
  var hasLoadedLog by remember(log) { mutableStateOf(false) }
  val logScrollState = rememberScrollState()
  val currentState = state
  var includeConnection by remember(connectionResult) { mutableStateOf(false) }
  val connectionSummary = connectionResult?.let {
    stringResource(R.string.connection_summary, it.dnsText(), it.httpsText())
  }
  var timelineSearch by remember(log) { mutableStateOf("") }
  var severityFilter by remember(log) { mutableStateOf<TimelineLevel?>(null) }
  var componentFilter by remember(log) { mutableStateOf<String?>(null) }
  var groupAttempts by remember(log) { mutableStateOf(false) }
  var componentMenuOpen by remember(log) { mutableStateOf(false) }
  var copyStatus by remember(log) { mutableStateOf<String?>(null) }

  LaunchedEffect(log, currentState) {
    if (currentState is DiagnosticsState.Loading) {
      val shouldFollowTail = !hasLoadedLog || logScrollState.maxValue - logScrollState.value <= 80
      val result = log.execute(currentState.action)
      state = result
      if (currentState.action == DiagnosticsAction.READ && result is DiagnosticsState.Loaded) {
        lastUpdatedAt = System.currentTimeMillis()
        hasLoadedLog = true
        if (shouldFollowTail) {
          withFrameNanos {}
          logScrollState.animateScrollTo(logScrollState.maxValue)
        }
      }
    }
  }

  LaunchedEffect(log, activityStarted) {
    if (activityStarted) {
      while (isActive) {
        delay(DIAGNOSTICS_REFRESH_INTERVAL_MS)
        val observedState = state
        if (!sharing && observedState !is DiagnosticsState.Loading) {
          val shouldFollowTail = logScrollState.maxValue - logScrollState.value <= 80
          val refreshed = log.execute(DiagnosticsAction.READ)
          if (state === observedState) {
            state = refreshed
            if (refreshed is DiagnosticsState.Loaded) {
              lastUpdatedAt = System.currentTimeMillis()
              if (!hasLoadedLog || shouldFollowTail) {
                hasLoadedLog = true
                withFrameNanos {}
                logScrollState.animateScrollTo(logScrollState.maxValue)
              }
            }
          }
        }
      }
    }
  }

  val busy = sharing || currentState is DiagnosticsState.Loading
  val timelineEntries =
    (currentState as? DiagnosticsState.Loaded)
      ?.let { DiagnosticsTimeline.parse(it.content) }
      .orEmpty()
  val filteredEntries =
    DiagnosticsTimeline.filtered(timelineEntries, severityFilter, componentFilter, timelineSearch)
  val boundedEntries = DiagnosticsTimeline.bounded(filteredEntries)
  val timelineComponents = timelineEntries.map { it.component }.distinct().sorted()
  val filtersActive =
    severityFilter != null || componentFilter != null || timelineSearch.isNotBlank()
  val timelineSummary = DiagnosticsTimeline.summarize(timelineEntries)
  val timelineGroups =
    if (groupAttempts) DiagnosticsTimeline.groupForViewer(boundedEntries) else emptyList()
  LaunchedEffect(copyStatus) {
    if (copyStatus != null) {
      delay(5_000L)
      copyStatus = null
    }
  }
  val displayText =
    when (currentState) {
      is DiagnosticsState.Loading ->
        stringResource(
          when (currentState.action) {
            DiagnosticsAction.READ -> R.string.diagnostics_loading
            DiagnosticsAction.CLEAR -> R.string.diagnostics_clearing
          },
        )
      is DiagnosticsState.Loaded -> currentState.displayText
      DiagnosticsState.Cleared -> stringResource(R.string.diagnostics_cleared)
      is DiagnosticsState.Failed ->
        stringResource(
          when (currentState.action) {
            DiagnosticsAction.READ -> R.string.diagnostics_read_failed
            DiagnosticsAction.CLEAR -> R.string.diagnostics_clear_failed
          },
        )
    }
  val summary =
    (currentState as? DiagnosticsState.Loaded)?.content?.let(::summarizeDiagnosticEntries)
  val locale = LocalConfiguration.current.locales[0]
  val updatedAtText = lastUpdatedAt?.let {
    SimpleDateFormat("HH:mm:ss", locale).format(Date(it))
  }

  SettingsPageFrame(title = stringResource(R.string.diagnostics_title), onBack = onBack) {
    PageSection(title = stringResource(R.string.connection_title)) {
      Text(
        stringResource(R.string.connection_scope),
        color = LocalLauncherPalette.current.textSecondary,
      )
      OutlinedButton(onClick = onCheckConnection, enabled = !connectionBusy) {
        Text(stringResource(R.string.action_check_connection))
      }
      if (connectionBusy) {
        Text(
          stringResource(R.string.connection_checking),
          color = LocalLauncherPalette.current.textSecondary,
        )
      }
      if (connectionSummary != null) {
        Text(connectionSummary, color = LocalLauncherPalette.current.textPrimary)
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .toggleable(
                value = includeConnection,
                role = Role.Checkbox,
                onValueChange = { includeConnection = it },
              )
              .padding(vertical = DesignTokens.spaceSmall),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall),
        ) {
          Checkbox(checked = includeConnection, onCheckedChange = null)
          Text(
            stringResource(R.string.connection_include_in_share),
            color = LocalLauncherPalette.current.textSecondary,
          )
        }
      }
    }
    PageSection(title = stringResource(R.string.diagnostics_log_section)) {
      Text(
        stringResource(R.string.diagnostics_privacy_hint),
        color = LocalLauncherPalette.current.textSecondary,
        style = MaterialTheme.typography.bodySmall,
      )
      if (summary != null) {
        Text(
          stringResource(
            R.string.diagnostics_log_summary,
            summary.entries,
            summary.warnings,
            summary.errors,
          ),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.labelMedium,
        )
      }
      Text(
        stringResource(R.string.diagnostics_auto_refresh, DIAGNOSTICS_REFRESH_INTERVAL_SECONDS),
        color = LocalLauncherPalette.current.textSecondary,
        style = MaterialTheme.typography.bodySmall,
      )
      updatedAtText?.let {
        Text(
          stringResource(R.string.diagnostics_last_updated, it),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.labelSmall,
        )
      }
      if (currentState is DiagnosticsState.Loaded && timelineEntries.isNotEmpty()) {
        OutlinedTextField(
          value = timelineSearch,
          onValueChange = { timelineSearch = it },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
          placeholder = { Text(stringResource(R.string.diagnostics_timeline_search)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall)) {
          FilterChip(
            selected = severityFilter == null,
            onClick = { severityFilter = null },
            label = { Text(stringResource(R.string.diagnostics_severity_all)) },
          )
          FilterChip(
            selected = severityFilter == TimelineLevel.INFO,
            onClick = { severityFilter = TimelineLevel.INFO },
            label = { Text(stringResource(R.string.diagnostics_severity_info)) },
          )
          FilterChip(
            selected = severityFilter == TimelineLevel.WARNING,
            onClick = { severityFilter = TimelineLevel.WARNING },
            label = { Text(stringResource(R.string.diagnostics_severity_warning)) },
          )
          FilterChip(
            selected = severityFilter == TimelineLevel.ERROR,
            onClick = { severityFilter = TimelineLevel.ERROR },
            label = { Text(stringResource(R.string.diagnostics_severity_error)) },
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall)) {
          FilterChip(
            selected = groupAttempts,
            onClick = { groupAttempts = !groupAttempts },
            label = { Text(stringResource(R.string.diagnostics_group_attempts)) },
          )
          Box {
            OutlinedButton(onClick = { componentMenuOpen = true }) {
              Text(
                componentFilter
                  ?: stringResource(R.string.diagnostics_component_all),
              )
            }
            DropdownMenu(
              expanded = componentMenuOpen,
              onDismissRequest = { componentMenuOpen = false },
            ) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.diagnostics_component_all)) },
                onClick = {
                  componentFilter = null
                  componentMenuOpen = false
                },
              )
              timelineComponents.forEach { component ->
                DropdownMenuItem(
                  text = { Text(component) },
                  onClick = {
                    componentFilter = component
                    componentMenuOpen = false
                  },
                )
              }
            }
          }
        }
        Text(
          stringResource(
            R.string.diagnostics_timeline_showing,
            boundedEntries.size,
            filteredEntries.size,
          ),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.labelMedium,
        )
        Text(
          stringResource(
            R.string.diagnostics_timeline_summary,
            timelineSummary.navigationFailures,
            timelineSummary.recoveryAttempts,
            timelineSummary.javascriptErrors,
            timelineSummary.bridgeFailures,
          ),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.labelMedium,
        )
      }
      Surface(
        modifier = Modifier.fillMaxWidth().height(240.dp),
        color = LocalLauncherPalette.current.logSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, LocalLauncherPalette.current.accent.copy(alpha = 0.32f)),
      ) {
        Column(
          modifier =
            Modifier.fillMaxSize()
              .verticalScroll(logScrollState)
              .padding(DesignTokens.spaceSection),
        ) {
          if (currentState is DiagnosticsState.Loaded && timelineEntries.isNotEmpty()) {
            if (boundedEntries.isEmpty()) {
              Text(
                stringResource(R.string.diagnostics_timeline_no_matches),
                color = LocalLauncherPalette.current.textSecondary,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              )
            } else if (groupAttempts) {
              timelineGroups.forEach { group -> TimelineGroupSection(group) }
            } else {
              boundedEntries.forEach { entry ->
                Text(
                  DiagnosticsTimeline.renderEntry(entry),
                  color = TimelineEntryColor(entry.level),
                  style =
                    MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
              }
            }
          } else {
            Text(
              displayText,
              color =
                if (currentState is DiagnosticsState.Failed) MaterialTheme.colorScheme.error
                else LocalLauncherPalette.current.textBody,
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
          }
        }
      }
      Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall)) {
        OutlinedButton(
          onClick = {
            if (state !is DiagnosticsState.Loading) {
              state = DiagnosticsState.Loading(DiagnosticsAction.READ)
            }
          },
          enabled = !busy,
        ) {
          Text(stringResource(R.string.action_refresh))
        }
        OutlinedButton(
          onClick = { confirmClearLogs = true },
          enabled = !busy,
        ) {
          Text(stringResource(R.string.diagnostics_clear))
        }
        OutlinedButton(
          onClick = {
            val loaded = currentState as? DiagnosticsState.Loaded ?: return@OutlinedButton
            scope.launch {
              val text =
                withContext(Dispatchers.IO) {
                  if (filtersActive) {
                    DiagnosticsTimeline.formatForCopy(
                      DiagnosticsTimeline.filtered(
                        DiagnosticsTimeline.parse(loaded.content),
                        severityFilter,
                        componentFilter,
                        timelineSearch,
                      ),
                    )
                  } else {
                    loaded.content
                  }
                }
              copyStatus =
                if (text.isBlank()) {
                  context.getString(R.string.diagnostics_copy_empty)
                } else {
                  val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                  try {
                    if (clipboard == null) {
                      context.getString(R.string.diagnostics_copy_failed)
                    } else {
                      clipboard.setPrimaryClip(ClipData.newPlainText("diagnostics", text))
                      context.getString(R.string.diagnostics_copy_done)
                    }
                  } catch (_: RuntimeException) {
                    context.getString(R.string.diagnostics_copy_failed)
                  }
                }
            }
          },
          enabled = !busy && currentState is DiagnosticsState.Loaded,
        ) {
          Text(stringResource(R.string.diagnostics_copy_logs))
        }
      }
      copyStatus?.let {
        Text(
          it,
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.labelSmall,
        )
      }
      if (confirmClearLogs) {
        androidx.compose.material3.AlertDialog(
          onDismissRequest = { confirmClearLogs = false },
          title = { Text(stringResource(R.string.diagnostics_clear_confirm_title)) },
          text = { Text(stringResource(R.string.diagnostics_clear_confirm_message)) },
          confirmButton = {
            TextButton(
              onClick = {
                confirmClearLogs = false
                state = DiagnosticsState.Loading(DiagnosticsAction.CLEAR)
              },
            ) {
              Text(stringResource(R.string.diagnostics_clear_confirm_confirm))
            }
          },
          dismissButton = {
            TextButton(onClick = { confirmClearLogs = false }) {
              Text(stringResource(R.string.action_cancel))
            }
          },
        )
      }
      Button(
        onClick = {
          if (!sharing && state is DiagnosticsState.Loaded) {
            sharing = true
            scope.launch {
              try {
                val share = withContext(Dispatchers.IO) { Diagnostics.shareIntent(context) }
                if (includeConnection && connectionSummary != null) {
                  val existingText = share.getStringExtra(Intent.EXTRA_TEXT)
                  val combinedText =
                    listOfNotNull(
                        connectionSummary,
                        existingText?.takeIf { it.isNotBlank() },
                      )
                      .joinToString("\n\n")
                  share.putExtra(Intent.EXTRA_TEXT, combinedText)
                }
                context.startActivity(
                  Intent.createChooser(
                    share,
                    context.getString(R.string.diagnostics_share_chooser),
                  ),
                )
              } catch (_: java.io.IOException) {
                state = DiagnosticsState.Failed(DiagnosticsAction.READ)
              } catch (_: SecurityException) {
                state = DiagnosticsState.Failed(DiagnosticsAction.READ)
              } finally {
                sharing = false
              }
            }
          }
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy && currentState is DiagnosticsState.Loaded,
      ) {
        Text(stringResource(R.string.diagnostics_share))
      }
    }
    val debuggable =
      remember(context) {
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
      }
    if (debuggable && workerDiagnosticsController != null) {
      PageSection(title = stringResource(R.string.worker_diagnostics_section)) {
        WorkerDiagnosticsSection(workerDiagnosticsController)
      }
    }
  }
}

/** Viewer color for one timeline entry's severity. */
@Composable
private fun TimelineEntryColor(level: TimelineLevel): Color =
  when (level) {
    TimelineLevel.ERROR -> MaterialTheme.colorScheme.error
    TimelineLevel.WARNING -> MaterialTheme.colorScheme.tertiary
    else -> LocalLauncherPalette.current.textBody
  }

/** One correlated attempt (or the explicit uncorrelated bucket) with its indented entries. */
@Composable
private fun TimelineGroupSection(group: TimelineGroup) {
  val headerText =
    if (group.id.isEmpty()) {
      stringResource(R.string.diagnostics_timeline_uncorrelated)
    } else {
      stringResource(
        R.string.diagnostics_timeline_group_header,
        group.kind,
        group.id.take(8),
        group.entries.size,
        DiagnosticsTimeline.formatElapsedRange(group.firstElapsedMs, group.lastElapsedMs),
      )
    }
  Text(
    headerText,
    color = LocalLauncherPalette.current.textSecondary,
    style = MaterialTheme.typography.labelSmall,
  )
  group.entries.forEach { entry ->
    Text(
      DiagnosticsTimeline.renderEntry(entry),
      modifier = Modifier.padding(start = DesignTokens.spaceSmall),
      color = TimelineEntryColor(entry.level),
      style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
    )
  }
}

@Composable
internal fun WorkerDiagnosticsSection(
  controller: WorkerDiagnosticsProvider,
  pollIntervalMs: Long = 5_000L,
) {
  var snapshot by remember { mutableStateOf<WorkerDiagnosticsSnapshot?>(null) }
  var unavailable by remember { mutableStateOf(false) }
  var pending by remember { mutableStateOf(false) }
  val viewContext = LocalContext.current
  val started = rememberLifecycleStarted(viewContext as? LifecycleOwner)
  val latestStarted = rememberUpdatedState(started)

  fun refresh() {
    if (pending) return
    pending = true
    controller.requestWorkerDiagnostics { result ->
      pending = false
      if (result == null) {
        unavailable = true
      } else {
        unavailable = false
        snapshot = result
      }
    }
  }

  LaunchedEffect(controller) {
    if (latestStarted.value) refresh()
    while (isActive) {
      delay(pollIntervalMs)
      if (latestStarted.value) refresh()
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spaceSmall)) {
    val current = snapshot
    when {
      current == null && unavailable ->
        Text(
          stringResource(R.string.worker_diagnostics_unavailable),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.bodySmall,
        )
      current == null ->
        Text(
          stringResource(R.string.worker_diagnostics_loading),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.bodySmall,
        )
      else -> {
        Text(
          stringResource(R.string.worker_diagnostics_live, current.liveWorkers, current.maxWorkers),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          stringResource(
            R.string.worker_diagnostics_totals,
            current.bootedTotal,
            current.failedTotal,
            current.terminatedTotal,
          ),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          stringResource(
            R.string.worker_diagnostics_requests,
            current.requestGranted,
            current.requestPeakGranted,
            current.requestQueued,
            current.requestPeakQueued,
            current.maxInflightRequests,
            current.maxPendingRequests,
          ),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          stringResource(
            R.string.worker_diagnostics_mask,
            stringResource(
              if (current.maskShared) R.string.worker_diagnostics_shared_yes
              else R.string.worker_diagnostics_shared_no,
            ),
            current.maskBytes,
            current.maxMaskBytes,
            current.maskBootsServed,
            current.maskFallbackCopies,
          ),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          current.hardwareConcurrency?.let { stringResource(R.string.worker_diagnostics_cores, it) }
            ?: stringResource(R.string.worker_diagnostics_cores_unknown),
          color = LocalLauncherPalette.current.textBody,
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          stringResource(R.string.worker_diagnostics_pool_unknown),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.bodySmall,
        )
        if (current.workers.isEmpty()) {
          Text(
            stringResource(R.string.worker_diagnostics_empty),
            color = LocalLauncherPalette.current.textSecondary,
            style = MaterialTheme.typography.bodySmall,
          )
        } else {
          current.workers.forEach { worker ->
            val upSeconds = (current.capturedAtMs - worker.createdAtMs).coerceAtLeast(0L) / 1000L
            val changedSeconds =
              (current.capturedAtMs - worker.lastChangeMs).coerceAtLeast(0L) / 1000L
            Text(
              stringResource(
                R.string.worker_diagnostics_worker_row,
                worker.id,
                worker.name,
                workerStateLabel(worker.state),
                upSeconds,
                changedSeconds,
              ),
              color = LocalLauncherPalette.current.textBody,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }
        Text(
          stringResource(
            R.string.worker_diagnostics_last_refresh,
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(current.capturedAtMs)),
          ),
          color = LocalLauncherPalette.current.textSecondary,
          style = MaterialTheme.typography.bodySmall,
        )
      }
    }
    OutlinedButton(onClick = { refresh() }, enabled = !pending) {
      Text(stringResource(R.string.action_refresh))
    }
  }
}

@Composable
private fun workerStateLabel(state: String): String =
  stringResource(
    when (state) {
      "booting" -> R.string.worker_state_booting
      "ready" -> R.string.worker_state_ready
      "failed" -> R.string.worker_state_failed
      "terminated" -> R.string.worker_state_terminated
      else -> R.string.worker_state_unknown
    },
  )

@Composable
// All launcher-owned update-page copy is sourced from default Android string resources.
internal fun UpdateScreen(
  update: AppUpdateInfo?,
  message: String?,
  updateFailed: Boolean,
  onCheckConnection: () -> Unit,
  isChecking: Boolean,
  isDownloading: Boolean,
  downloadingDelta: Boolean,
  progress: UpdateProgressState,
  onBack: () -> Unit,
  onDownload: (preferDelta: Boolean) -> Unit,
) {
  SettingsPageFrame(title = stringResource(R.string.updates_title), onBack = onBack) {
    PageSection(title = stringResource(R.string.updates_status_section)) {
      when {
        isChecking -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            stringResource(R.string.updates_checking),
            color = LocalLauncherPalette.current.textSecondary,
          )
        }
        update != null -> {
          Text(
            stringResource(R.string.updates_available, update.version),
            color = LocalLauncherPalette.current.textPrimary,
          )
          if (update.patch != null) {
            val patchMib =
              String.format(java.util.Locale.US, "%.1f", update.patch.size / 1024.0 / 1024.0)
            Text(
              stringResource(R.string.updates_delta_available, patchMib),
              color = LocalLauncherPalette.current.textSecondary,
            )
          }
          val releaseNotes = update.releaseNotes
          val notesPreview = remember(releaseNotes) { releaseNotesPreview(releaseNotes) }
          if (notesPreview.isNotBlank()) {
            Text(notesPreview, color = LocalLauncherPalette.current.textSecondary)
          }
          if (notesPreview.length < releaseNotes.length) {
            Text(
              stringResource(R.string.updates_release_notes_truncated),
              color = LocalLauncherPalette.current.textSecondary,
            )
          }
          if (isDownloading) {
            val downloadLabel =
              when (progress.stage) {
                UpdateStage.DIFFERENTIAL_DOWNLOAD ->
                  stringResource(R.string.updates_downloading_delta)
                UpdateStage.FULL_DOWNLOAD -> stringResource(R.string.updates_downloading_full)
                UpdateStage.VERIFYING -> stringResource(R.string.updates_verifying)
                UpdateStage.READY -> stringResource(R.string.updates_ready)
                else ->
                  if (downloadingDelta) stringResource(R.string.updates_downloading_delta)
                  else stringResource(R.string.updates_downloading_full)
              }
            val progressPercent = progress.percent
            if (progressPercent != null) {
              LinearProgressIndicator(
                progress = { progressPercent / 100f },
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(downloadLabel, color = LocalLauncherPalette.current.textSecondary)
            if (progress.downloadAttempt > 1) {
              Text(
                stringResource(R.string.updates_retrying_attempt, progress.downloadAttempt),
                color = LocalLauncherPalette.current.textSecondary,
              )
            }
            val totalLabel =
              if (progress.totalKnown) formatBytes(progress.totalBytes)
              else stringResource(R.string.updates_unknown_size)
            Text(
              if (progress.totalKnown) {
                stringResource(
                  R.string.updates_progress_bytes,
                  formatBytes(progress.receivedBytes),
                  totalLabel,
                )
              } else {
                stringResource(
                  R.string.updates_progress_received,
                  formatBytes(progress.receivedBytes),
                )
              },
              color = LocalLauncherPalette.current.textSecondary,
            )
            progress.estimatedBytesPerSecond?.let { rate ->
              Text(
                stringResource(R.string.updates_progress_speed, formatBytes(rate)),
                color = LocalLauncherPalette.current.textSecondary,
              )
            }
            progress.estimatedSecondsRemaining?.let { seconds ->
              Text(
                stringResource(R.string.updates_progress_eta, seconds),
                color = LocalLauncherPalette.current.textSecondary,
              )
            }
            if (progress.fallbackToFull) {
              Text(
                stringResource(R.string.updates_fallback_full),
                color = LocalLauncherPalette.current.textSecondary,
              )
            }
          } else if (progress.stage == UpdateStage.FAILED) {
            Text(
              progress.failureMessage
                ?: message
                ?: stringResource(R.string.updates_download_failed),
              color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(
              onClick = {
                onDownload(downloadingDelta)
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(stringResource(R.string.updates_retry_download))
            }
            if (update.patch != null && downloadingDelta) {
              TextButton(onClick = { onDownload(false) }, modifier = Modifier.fillMaxWidth()) {
                Text(
                  stringResource(
                    if (progress.fallbackToFull) R.string.updates_retry_full
                    else R.string.updates_download_full_instead,
                  ),
                )
              }
            }
          } else {
            Button(
              onClick = {
                onDownload(update.patch != null)
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                if (update.patch != null) stringResource(R.string.updates_download_smaller)
                else stringResource(R.string.updates_download_full),
              )
            }
            if (update.patch != null) {
              OutlinedButton(
                onClick = {
                  onDownload(false)
                },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(stringResource(R.string.updates_download_full_instead))
              }
            }
          }
        }
        else ->
          Text(
            message ?: stringResource(R.string.updates_no_info),
            color = LocalLauncherPalette.current.textSecondary,
          )
      }
    }
    if (updateFailed && !isChecking && !isDownloading) {
      Text(
        stringResource(R.string.connection_update_scope),
        color = LocalLauncherPalette.current.textSecondary,
      )
      ConnectionFailureActions(onCheckConnection)
    }
    if (message != null && update != null && progress.stage != UpdateStage.FAILED) {
      PageSection(title = stringResource(R.string.updates_download_status)) {
        Text(message, color = LocalLauncherPalette.current.textSecondary)
      }
    }
  }
}

@Composable
private fun SettingsPageFrame(
  title: String,
  onBack: () -> Unit,
  content: @Composable () -> Unit,
) {
  val palette = LocalLauncherPalette.current
  BoxWithConstraints(
    modifier =
      Modifier.fillMaxSize()
        .background(Brush.verticalGradient(palette.homeGradient()))
        .addSubtleTexture(palette.accent),
  ) {
    val widthDp = maxWidth.value.toInt()
    val maxContentWidth = LauncherLayoutPolicy.settingsContentMaxWidthDp(widthDp).dp
    val horizontalPadding = LauncherLayoutPolicy.pageHorizontalPaddingDp(widthDp).dp
    Column(
      modifier =
        Modifier.widthIn(max = maxContentWidth)
          .fillMaxWidth()
          .fillMaxHeight()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = horizontalPadding, vertical = 18.dp)
          .align(Alignment.TopCenter),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(Modifier.weight(1f)) {
          Text(
            title,
            color = LocalLauncherPalette.current.textPrimary,
            style = MaterialTheme.typography.headlineSmall,
          )
          Text(
            stringResource(R.string.settings_brand_mark),
            color = LocalLauncherPalette.current.accent,
            style = MaterialTheme.typography.labelSmall,
          )
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
      }
      content()
      Spacer(Modifier.height(12.dp))
    }
  }
}

@Composable
private fun PageSection(
  title: String,
  content: @Composable () -> Unit,
) {
  val palette = LocalLauncherPalette.current
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = palette.panel),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.24f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(DesignTokens.spaceSection),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        title,
        color = palette.accent,
        style = MaterialTheme.typography.titleSmall,
      )
      content()
    }
  }
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, color = LocalLauncherPalette.current.textSecondary, modifier = Modifier.weight(1f))
    Text(value, color = LocalLauncherPalette.current.textPrimary, fontWeight = FontWeight.SemiBold)
  }
}

private fun formatBytes(value: Long): String {
  if (value < 1024L) return "$value B"
  val units = listOf("KiB", "MiB", "GiB")
  var amount = value.toDouble()
  var index = -1
  do {
    amount /= 1024.0
    index++
  } while (amount >= 1024.0 && index < units.lastIndex)
  return String.format(java.util.Locale.US, "%.1f %s", amount, units[index])
}
