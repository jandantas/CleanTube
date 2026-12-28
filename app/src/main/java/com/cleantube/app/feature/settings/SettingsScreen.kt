package com.cleantube.app.feature.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.R
import com.cleantube.app.core.model.ShortsDeepLinkBehavior
import com.cleantube.app.core.model.ThemeMode
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val QUALITY_OPTIONS = listOf(1080, 720, 480, 360)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onLoginClick: () -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val account by viewModel.account.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showDeepLinkDialog by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = viewModel.exportBackupJson()
            result.fold(
                onSuccess = { json ->
                    val written = writeTextToUri(context, uri, json)
                    if (written) {
                        viewModel.showStatusMessage(context.getString(R.string.you_backup_exported))
                    } else {
                        viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                    }
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val payload = readTextAndNameFromUri(context, uri)
            if (payload == null) {
                viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                return@launch
            }
            val result = viewModel.importBackupJson(payload.first)
            result.fold(
                onSuccess = {
                    viewModel.showStatusMessage(context.getString(R.string.you_backup_imported))
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    val importTakeoutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val payload = readTextAndNameFromUri(context, uri)
            if (payload == null) {
                viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                return@launch
            }
            val result = viewModel.importTakeoutSubscriptions(
                content = payload.first,
                fileName = payload.second
            )
            result.fold(
                onSuccess = { count ->
                    viewModel.showStatusMessage(
                        context.getString(R.string.you_takeout_imported, count)
                    )
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = bottomContentPadding)
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.textPrimary,
                    navigationIconContentColor = colors.textPrimary
                ),
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 28.dp)
        ) {
            // Section 0: Conta do YouTube (Sem anúncios · Sem Shorts)
            item(key = "section_account") {
                SettingsSectionHeader(text = stringResource(R.string.auth_section_account))

                if (!account.isSignedIn) {
                    SettingsClickableRow(
                        icon = Icons.AutoMirrored.Outlined.Login,
                        title = stringResource(R.string.auth_login_button),
                        subtitle = stringResource(R.string.auth_signed_out_desc),
                        onClick = onLoginClick
                    )
                } else {
                    SettingsClickableRow(
                        icon = Icons.Outlined.Sync,
                        title = account.displayName.ifBlank {
                            stringResource(R.string.auth_default_account_name)
                        },
                        subtitle = account.handle ?: account.email ?: stringResource(R.string.auth_account_badge),
                        onClick = {
                            coroutineScope.launch {
                                viewModel.syncAccountSubscriptions().fold(
                                    onSuccess = { count ->
                                        viewModel.showStatusMessage(
                                            context.getString(R.string.auth_sync_success, count)
                                        )
                                    },
                                    onFailure = {
                                        viewModel.showStatusMessage(
                                            context.getString(R.string.auth_sync_error)
                                        )
                                    }
                                )
                            }
                        }
                    )
                    SettingsClickableRow(
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        title = stringResource(R.string.auth_sign_out),
                        subtitle = stringResource(R.string.auth_sign_out_subtitle),
                        onClick = { showSignOutDialog = true }
                    )
                }

                SettingsDivider()
            }

            // Section 1: Aparência e reprodução
            item(key = "section_appearance") {
                SettingsSectionHeader(text = stringResource(R.string.settings_section_appearance))

                SettingsClickableRow(
                    icon = Icons.Outlined.Palette,
                    title = stringResource(R.string.settings_theme),
                    subtitle = stringResource(settings.themeMode.labelResId()),
                    onClick = { showThemeDialog = true }
                )

                SettingsClickableRow(
                    icon = Icons.Outlined.HighQuality,
                    title = stringResource(R.string.settings_default_quality),
                    subtitle = "${settings.defaultQualityHeight}p",
                    onClick = { showQualityDialog = true }
                )

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_autoplay),
                    subtitle = stringResource(R.string.settings_autoplay_desc),
                    checked = settings.autoplayEnabled,
                    onCheckedChange = { viewModel.setAutoplayEnabled(it) }
                )

                SettingsDivider()
            }

            // Section 2: Proteção anti-Shorts
            item(key = "section_anti_shorts") {
                SettingsSectionHeader(text = stringResource(R.string.settings_section_anti_shorts))

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_strict_60s),
                    subtitle = stringResource(R.string.settings_strict_60s_desc),
                    checked = settings.strictShortDurationFilterEnabled,
                    onCheckedChange = { viewModel.setStrictShortDurationFilterEnabled(it) }
                )

                SettingsClickableRow(
                    icon = Icons.Outlined.Link,
                    title = stringResource(R.string.settings_deeplink_behavior),
                    subtitle = stringResource(settings.shortsDeepLinkBehavior.labelResId()),
                    onClick = { showDeepLinkDialog = true }
                )

                SettingsDivider()
            }

            // Section 3: Filtros anti-distração
            item(key = "section_distraction") {
                SettingsSectionHeader(text = stringResource(R.string.settings_section_distraction))

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_hide_comments),
                    subtitle = stringResource(R.string.settings_hide_comments_desc),
                    checked = settings.hideComments,
                    onCheckedChange = { viewModel.setHideComments(it) }
                )

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_hide_recommendations),
                    subtitle = stringResource(R.string.settings_hide_recommendations_desc),
                    checked = settings.hideRecommendations,
                    onCheckedChange = { viewModel.setHideRecommendations(it) }
                )

                SettingsDivider()
            }

            // Section 4: Dados locais
            item(key = "section_data") {
                SettingsSectionHeader(text = stringResource(R.string.settings_section_data))

                SettingsClickableRow(
                    icon = Icons.Outlined.Download,
                    title = stringResource(R.string.you_menu_export_backup),
                    onClick = { exportBackupLauncher.launch("cleantube_backup.json") }
                )

                SettingsClickableRow(
                    icon = Icons.Outlined.Upload,
                    title = stringResource(R.string.you_menu_import_backup),
                    onClick = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                    }
                )

                SettingsClickableRow(
                    icon = Icons.Outlined.FileUpload,
                    title = stringResource(R.string.you_menu_import_takeout),
                    onClick = {
                        importTakeoutLauncher.launch(
                            arrayOf("text/*", "application/json", "text/csv", "*/*")
                        )
                    }
                )
            }
        }
    }

    if (showThemeDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selectedOption = settings.themeMode,
            labelProvider = { stringResource(it.labelResId()) },
            onSelect = {
                viewModel.setThemeMode(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showQualityDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_default_quality),
            options = QUALITY_OPTIONS,
            selectedOption = settings.defaultQualityHeight,
            labelProvider = { "${it}p" },
            onSelect = {
                viewModel.setDefaultQualityHeight(it)
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false }
        )
    }

    if (showDeepLinkDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_deeplink_behavior),
            options = ShortsDeepLinkBehavior.entries,
            selectedOption = settings.shortsDeepLinkBehavior,
            labelProvider = { stringResource(it.labelResId()) },
            onSelect = {
                viewModel.setShortsDeepLinkBehavior(it)
                showDeepLinkDialog = false
            },
            onDismiss = { showDeepLinkDialog = false }
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = {
                Text(text = stringResource(R.string.auth_sign_out_title))
            },
            text = {
                Text(text = stringResource(R.string.auth_sign_out_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut {
                            viewModel.showStatusMessage(context.getString(R.string.auth_signed_out))
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.auth_sign_out),
                        color = colors.brandRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = colors.textSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    val colors = CleanTubeThemeTokens.colors
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        ),
        color = colors.textSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsDivider() {
    val colors = CleanTubeThemeTokens.colors
    Spacer(modifier = Modifier.height(6.dp))
    HorizontalDivider(color = colors.subtleDivider)
}

@Composable
private fun SettingsClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.chipSelectedText,
                checkedTrackColor = colors.chipSelected,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.surfaceElevated,
                uncheckedBorderColor = colors.subtleDivider
            )
        )
    }
}

@Composable
private fun <T> SingleChoiceDialog(
    title: String,
    options: List<T>,
    selectedOption: T,
    labelProvider: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheetSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEach { option ->
                    val isSelected = option == selectedOption
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelect(option) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.chipSelected,
                                unselectedColor = colors.textSecondary
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = labelProvider(option),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.cancel),
                    color = colors.textSecondary
                )
            }
        }
    )
}

private fun ThemeMode.labelResId(): Int = when (this) {
    ThemeMode.DARK -> R.string.settings_theme_dark
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.SYSTEM -> R.string.settings_theme_system
}

private fun ShortsDeepLinkBehavior.labelResId(): Int = when (this) {
    ShortsDeepLinkBehavior.OPEN_IN_NORMAL_PLAYER -> R.string.settings_deeplink_open
    ShortsDeepLinkBehavior.ASK_USER -> R.string.settings_deeplink_ask
    ShortsDeepLinkBehavior.BLOCK -> R.string.settings_deeplink_block
}

private suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.flush()
                true
            } ?: false
        }.getOrDefault(false)
    }

private suspend fun readTextAndNameFromUri(context: Context, uri: Uri): Pair<String, String?>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val fileName = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() } ?: return@runCatching null
            text to fileName
        }.getOrNull()
    }
