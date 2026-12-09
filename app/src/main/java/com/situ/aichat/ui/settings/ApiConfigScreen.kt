package com.situ.aichat.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.share.ApiConfigShareCodec
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppDialogTone
import com.situ.aichat.ui.designsystem.AppSaverIcons
import com.situ.aichat.ui.designsystem.AppSnackbarHost
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTopBarAction
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiConfigScreen(
    onBack: () -> Unit,
    onEditConfig: (String) -> Unit,
    onOpenScan: () -> Unit = {},
    scannedConfig: String? = null,
    onScanConsumed: () -> Unit = {},
    onOpenApiFunctions: () -> Unit = {},
    viewModel: ApiConfigViewModel = hiltViewModel(),
) {
    val configs by viewModel.configs.collectAsStateWithLifecycle()
    val configsLoaded by viewModel.configsLoaded.collectAsStateWithLifecycle()
    val activeConfig by viewModel.activeConfig.collectAsStateWithLifecycle()
    val detecting by viewModel.detecting.collectAsStateWithLifecycle()
    val modelCatalogState by viewModel.modelCatalogState.collectAsStateWithLifecycle()
    val balances by viewModel.balances.collectAsStateWithLifecycle()
    val assignments by viewModel.assignments.collectAsStateWithLifecycle()
    val chatVisionHint by viewModel.chatVisionHint.collectAsStateWithLifecycle()
    val imageVisionHint by viewModel.imageUnderstandingVisionHint.collectAsStateWithLifecycle()
    val undetermined by viewModel.undetermined.collectAsStateWithLifecycle()
    val exportPayload by viewModel.exportPayload.collectAsStateWithLifecycle()
    val cacheSaverEnabled by viewModel.cacheSaverEnabled.collectAsStateWithLifecycle()

    LaunchedEffect(configs.isNotEmpty()) {
        if (configs.isNotEmpty()) viewModel.refreshBalances()
    }

    ApiConfigScreenContent(
        configs = configs, configsLoaded = configsLoaded, activeConfig = activeConfig,
        detecting = detecting, undetermined = undetermined, modelCatalogState = modelCatalogState,
        balances = balances, assignments = assignments, chatVisionHint = chatVisionHint,
        imageVisionHint = imageVisionHint, exportPayload = exportPayload, cacheSaverEnabled = cacheSaverEnabled,
        feedbackFlow = viewModel.feedback, scannedConfig = scannedConfig,
        onBack = onBack, onEditConfig = onEditConfig, onOpenScan = onOpenScan,
        onScanConsumed = onScanConsumed, onOpenApiFunctions = onOpenApiFunctions,
        onClearModels = viewModel::clearModels, onFetchModels = viewModel::fetchModels,
        onSaveConfig = viewModel::save, onActivate = viewModel::activate, onClone = viewModel::clone,
        onExportQr = viewModel::exportQr, onDismissExportQr = viewModel::dismissExportQr,
        onRedetect = viewModel::redetect, onRefreshBalance = viewModel::refreshBalance,
        onDelete = viewModel::delete, onSelectGroup = viewModel::setGroupAssignment,
        onCacheSaverChange = viewModel::setCacheSaverEnabled,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiConfigScreenContent(
    configs: List<ApiConfigEntity>,
    configsLoaded: Boolean,
    activeConfig: ApiConfigEntity?,
    detecting: Set<String>,
    undetermined: Set<String>,
    modelCatalogState: ModelCatalogUiState,
    balances: Map<String, ApiBalanceResult>,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    exportPayload: String?,
    cacheSaverEnabled: Boolean,
    feedbackFlow: Flow<ApiSaveFeedback>,
    scannedConfig: String?,
    onBack: () -> Unit,
    onEditConfig: (String) -> Unit,
    onOpenScan: () -> Unit,
    onScanConsumed: () -> Unit,
    onOpenApiFunctions: () -> Unit,
    onClearModels: () -> Unit,
    onFetchModels: (ApiProviderType, String, String) -> Unit,
    onSaveConfig: (ApiProviderType, String, String, String) -> Unit,
    onActivate: (String) -> Unit,
    onClone: (String) -> Unit,
    onExportQr: (String) -> Unit,
    onDismissExportQr: () -> Unit,
    onRedetect: (String) -> Unit,
    onRefreshBalance: (String) -> Unit,
    onDelete: (ApiConfigEntity) -> Unit,
    onSelectGroup: (ApiFunctionGroup, String?) -> Unit,
    onCacheSaverChange: (Boolean) -> Unit,
) {
    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showNotice: (String) -> Unit = { msg -> scope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar(msg) } }
    var draft by remember { mutableStateOf(ApiConfigFormDraft()) }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var addSheetPage by remember { mutableStateOf(ApiAddSheetPage.Form) }
    var showInlineCatalogSheet by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<ApiModelPickerTarget.Group?>(null) }
    var pendingDeleteUuid by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    val localNetGate = rememberLocalNetworkPermissionGate()

    LaunchedEffect(configs.isEmpty()) { if (configs.isEmpty()) pickerTarget = null }

    val savedMsg = stringResource(R.string.api_config_saved)
    val keychainFailMsg = stringResource(R.string.api_save_failed_keychain)
    val dbFailMsg = stringResource(R.string.api_save_failed_db)
    LaunchedEffect(feedbackFlow) {
        feedbackFlow.collect { fb ->
            isSaving = false
            when (fb) {
                ApiSaveFeedback.SavedCreate -> {
                    draft = draft.copy(apiKey = "")
                    showAddSheet = false
                    addSheetPage = ApiAddSheetPage.Form
                    showNotice(savedMsg)
                }
                ApiSaveFeedback.KeychainFailed -> showNotice(keychainFailMsg)
                ApiSaveFeedback.DbFailed -> showNotice(dbFailMsg)
            }
        }
    }

    val scanImportedMsg = stringResource(R.string.api_scan_imported)
    val scanInvalidMsg = stringResource(R.string.api_scan_invalid)
    LaunchedEffect(scannedConfig, configsLoaded) {
        val raw = scannedConfig ?: return@LaunchedEffect
        if (!configsLoaded) return@LaunchedEffect
        val decoded = ApiConfigShareCodec.decode(raw)
        onScanConsumed()
        if (decoded != null) {
            draft = ApiConfigFormDraft(
                provider = decoded.provider,
                baseUrl = decoded.baseUrl.ifBlank { decoded.provider.defaultBaseUrl },
                model = decoded.model.ifBlank { decoded.provider.defaultModelName },
                apiKey = decoded.key,
            )
            onClearModels()
            if (configs.isNotEmpty()) { addSheetPage = ApiAddSheetPage.Form; showAddSheet = true }
            showNotice(scanImportedMsg)
        } else {
            showNotice(scanInvalidMsg)
        }
    }

    val openAddSheet = { addSheetPage = ApiAddSheetPage.Form; showAddSheet = true }
    val onProviderChange: (ApiProviderType) -> Unit = { p ->
        draft = draft.copy(provider = p, baseUrl = p.defaultBaseUrl, model = p.defaultModelName); onClearModels()
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.api_config_page_title),
                onBack = onBack,
                lifted = listState.canScrollBackward,
                actions = {
                    AppTopBarAction(Icons.Filled.QrCodeScanner, stringResource(R.string.api_scan_import), onClick = onOpenScan)
                    if (configs.isNotEmpty()) {
                        AppTopBarAction(AppTopBarIcons.Add, stringResource(R.string.api_add_config), onClick = openAddSheet)
                    }
                },
            )
        },
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
    ) { padding ->
        if (!configsLoaded && configs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding))
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(padding).imePadding().contentMaxWidth(),
            ) {
                if (configs.isEmpty()) {
                    item(key = "configs-header") {
                        WarmSectionHeaderWithPill(
                            title = stringResource(R.string.api_empty_add_header),
                            actionLabel = stringResource(R.string.api_scan_import),
                            onAction = onOpenScan,
                        )
                    }
                    item(key = "empty-form") {
                        Column(Modifier.fillMaxWidth().appCardSurface().padding(16.dp)) {
                            ApiConfigFormBody(
                                draft = draft, catalogState = modelCatalogState, saving = isSaving,
                                onProviderChange = onProviderChange,
                                onBaseUrlChange = { draft = draft.copy(baseUrl = it); onClearModels() },
                                onModelChange = { draft = draft.copy(model = it) },
                                onApiKeyChange = { draft = draft.copy(apiKey = it); onClearModels() },
                                onOpenCatalog = {
                                    if (modelCatalogState is ModelCatalogUiState.Idle) {
                                        localNetGate.requestIfNeeded(draft.baseUrl) {
                                            onFetchModels(draft.provider, draft.baseUrl, draft.apiKey)
                                            showInlineCatalogSheet = true
                                        }
                                    } else {
                                        showInlineCatalogSheet = true
                                    }
                                },
                                onSave = {
                                    localNetGate.requestIfNeeded(draft.baseUrl, continueEvenIfDenied = true) {
                                        isSaving = true
                                        onSaveConfig(draft.provider, draft.baseUrl, draft.model, draft.apiKey)
                                    }
                                },
                            )
                        }
                    }
                    item(key = "empty-footer") {
                        Text(stringResource(R.string.api_empty_add_footer), style = AppTypography.caption, color = colors.text.secondary, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                } else {
                    item(key = "configs-header") {
                        WarmSectionHeaderWithPill(
                            title = stringResource(R.string.api_saved_section_count, configs.size),
                            actionLabel = "+ ${stringResource(R.string.api_add_config)}",
                            onAction = openAddSheet,
                        )
                    }
                    items(configs, key = { it.uuid }) { cfg ->
                        ApiConfigCard(
                            cfg = cfg, isDetecting = cfg.uuid in detecting, isUndetermined = cfg.uuid in undetermined,
                            balance = balances[cfg.uuid],
                            functionNames = ApiFunctionRouter.assignedFunctionDisplayNames(assignments, cfg.uuid, cfg.isActive),
                            onActivate = { onActivate(cfg.uuid) }, onEdit = { onEditConfig(cfg.uuid) },
                            onClone = { onClone(cfg.uuid) }, onExportQr = { onExportQr(cfg.uuid) },
                            onRedetect = { localNetGate.requestIfNeeded(cfg.baseURL) { onRedetect(cfg.uuid) } },
                            onRefreshBalance = { localNetGate.requestIfNeeded(cfg.baseURL) { onRefreshBalance(cfg.uuid) } },
                            onDelete = { pendingDeleteUuid = cfg.uuid },
                        )
                    }
                    item(key = "quick-assign") {
                        ApiFunctionQuickAssignCard(
                            configs = configs, activeConfig = activeConfig, assignments = assignments,
                            chatVisionHint = chatVisionHint, imageVisionHint = imageVisionHint,
                            onSelectGroup = onSelectGroup, onOpenFullTable = onOpenApiFunctions,
                            onPickGroup = { pickerTarget = ApiModelPickerTarget.Group(it) },
                        )
                    }
                    item(key = "cache-saver") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.api_section_cache_saver),
                                style = AppTypography.label, color = colors.text.secondary,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
                            )
                            Column(Modifier.fillMaxWidth().appCardSurface()) {
                                SettingsSwitchRow(
                                    title = stringResource(R.string.pm_saver_title),
                                    subtitle = stringResource(R.string.pm_saver_subtitle),
                                    icon = AppSaverIcons.Yen, checked = cacheSaverEnabled,
                                    onCheckedChange = onCacheSaverChange,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pickerTarget?.let { target ->
        val validUuids = remember(configs) { configs.map { it.uuid }.toSet() }
        val state = resolveGroupSelection(target.group, assignments, validUuids)
        ApiModelPickerSheet(
            targetTitle = stringResource(target.group.titleRes()),
            targetSubtitle = stringResource(target.group.subtitleRes()),
            configs = configs, activeConfig = activeConfig,
            selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid,
            isMixed = state is GroupAssignmentState.Mixed,
            onSelect = { uuid -> onSelectGroup(target.group, uuid) },
            onDismiss = { pickerTarget = null },
        )
    }
    if (showAddSheet) {
        ApiConfigAddSheet(
            page = addSheetPage, onPageChange = { addSheetPage = it }, draft = draft,
            catalogState = modelCatalogState, saving = isSaving, onProviderChange = onProviderChange,
            onBaseUrlChange = { draft = draft.copy(baseUrl = it); onClearModels() },
            onModelChange = { draft = draft.copy(model = it) },
            onApiKeyChange = { draft = draft.copy(apiKey = it); onClearModels() },
            onFetchModels = { localNetGate.requestIfNeeded(draft.baseUrl) { onFetchModels(draft.provider, draft.baseUrl, draft.apiKey) } },
            onOpenCatalog = {
                if (modelCatalogState is ModelCatalogUiState.Idle) {
                    localNetGate.requestIfNeeded(draft.baseUrl) {
                        onFetchModels(draft.provider, draft.baseUrl, draft.apiKey)
                        addSheetPage = ApiAddSheetPage.Catalog
                    }
                } else {
                    addSheetPage = ApiAddSheetPage.Catalog
                }
            },
            onSave = {
                localNetGate.requestIfNeeded(draft.baseUrl, continueEvenIfDenied = true) {
                    isSaving = true
                    onSaveConfig(draft.provider, draft.baseUrl, draft.model, draft.apiKey)
                }
            },
            onDismiss = { showAddSheet = false; addSheetPage = ApiAddSheetPage.Form },
        )
    }
    if (showInlineCatalogSheet) {
        ApiModelCatalogSheet(
            catalogState = modelCatalogState, selectedModelId = draft.model,
            onRefresh = { localNetGate.requestIfNeeded(draft.baseUrl) { onFetchModels(draft.provider, draft.baseUrl, draft.apiKey) } },
            onPickModel = { draft = draft.copy(model = it) },
            onDismiss = { showInlineCatalogSheet = false },
        )
    }
    pendingDeleteUuid?.let { uuid ->
        val cfg = configs.firstOrNull { it.uuid == uuid }
        if (cfg == null) pendingDeleteUuid = null
        else AppDialog(
            onDismissRequest = { pendingDeleteUuid = null },
            title = stringResource(R.string.settings_api_delete_confirm_title),
            body = stringResource(R.string.settings_api_delete_confirm_body, "${cfg.providerName} · ${cfg.modelName}"),
            confirmText = stringResource(R.string.action_delete), confirmTone = AppDialogTone.Danger,
            dismissText = stringResource(R.string.action_cancel),
            onConfirm = { onDelete(cfg); pendingDeleteUuid = null },
        )
    }
    exportPayload?.let { ExportQrDialog(payload = it, onDismiss = onDismissExportQr) }
    WarmLocalNetworkPermissionDialog(localNetGate)
}
