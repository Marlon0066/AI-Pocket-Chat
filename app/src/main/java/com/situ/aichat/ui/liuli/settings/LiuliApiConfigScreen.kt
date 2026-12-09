package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppSaverIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliSnackbarHost
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageCircleAction
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.liuli.page.liuliTouchHeight
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.settings.ApiAddSheetPage
import com.situ.aichat.ui.settings.ApiConfigFormDraft
import com.situ.aichat.ui.settings.ApiConfigViewModel
import com.situ.aichat.ui.settings.ApiFunctionGroup
import com.situ.aichat.ui.settings.ApiModelPickerTarget
import com.situ.aichat.ui.settings.ApiSaveFeedback
import com.situ.aichat.ui.settings.FunctionVisionHint
import com.situ.aichat.ui.settings.GroupAssignmentState
import com.situ.aichat.ui.settings.LiuliLocalNetworkPermissionDialog
import com.situ.aichat.ui.settings.ModelCatalogUiState
import com.situ.aichat.ui.settings.rememberLocalNetworkPermissionGate
import com.situ.aichat.ui.settings.resolveGroupSelection
import com.situ.aichat.ui.settings.subtitleRes
import com.situ.aichat.ui.settings.titleRes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private val HEADER_PILL_SHAPE = RoundedCornerShape(percent = 50)

/** 琉璃 2.0 API 配置页（板块序：我的模型配置 → 各场景分工 → 省流与缓存；全部弹层与弹窗托管于 LiuliPage 内容层内）。 */
@Composable
fun LiuliApiConfigScreen(
    onBack: () -> Unit,
    onEditConfig: (String) -> Unit,
    onOpenScan: () -> Unit = {},
    scannedConfig: String? = null,
    onScanConsumed: () -> Unit = {},
    onOpenApiFunctions: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: ApiConfigViewModel = hiltViewModel(),
    listState: LazyListState = rememberLazyListState(),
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

    LiuliApiConfigContent(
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
        onCacheSaverChange = viewModel::setCacheSaverEnabled, modifier = modifier, listState = listState,
    )
}

@Composable
internal fun LiuliApiConfigContent(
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
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val pageTitle = stringResource(R.string.api_config_page_title)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showNotice: (String) -> Unit = { msg -> scope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar(msg) } }
    var draft by remember { mutableStateOf(ApiConfigFormDraft()) }
    var inlineProviderMenuOpen by remember { mutableStateOf(false) }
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
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LiuliPage(
        title = pageTitle,
        onBack = onBack,
        collapsed = rememberLargeTitleCollapsed(listState),
        modifier = modifier,
        actions = {
            LiuliPageCircleAction(onClick = onOpenScan, contentDescription = stringResource(R.string.api_scan_import), icon = Icons.Filled.QrCodeScanner)
            if (configs.isNotEmpty()) {
                LiuliPageCircleAction(onClick = openAddSheet, contentDescription = stringResource(R.string.api_add_config), icon = AppTopBarIcons.Add)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(pageTitle) }
            if (configsLoaded && configs.isEmpty()) {
                item(key = "configs-header") {
                    LiuliSectionHeaderWithPill(
                        title = stringResource(R.string.api_empty_add_header),
                        actionLabel = stringResource(R.string.api_scan_import),
                        onAction = onOpenScan,
                    )
                }
                item(key = "empty-form") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter)) {
                        LiuliApiConfigForm(
                            provider = draft.provider, baseUrl = draft.baseUrl, model = draft.model, apiKey = draft.apiKey,
                            catalogState = modelCatalogState, providerMenuOpen = inlineProviderMenuOpen,
                            onProviderMenuOpenChange = { inlineProviderMenuOpen = it },
                            onProviderChange = onProviderChange,
                            onBaseUrlChange = { draft = draft.copy(baseUrl = it); onClearModels() },
                            onModelChange = { draft = draft.copy(model = it) },
                            onApiKeyChange = { draft = draft.copy(apiKey = it); onClearModels() },
                            onFetchModels = { localNetGate.requestIfNeeded(draft.baseUrl) { onFetchModels(draft.provider, draft.baseUrl, draft.apiKey) } },
                            onSave = {
                                localNetGate.requestIfNeeded(draft.baseUrl, continueEvenIfDenied = true) {
                                    isSaving = true
                                    onSaveConfig(draft.provider, draft.baseUrl, draft.model, draft.apiKey)
                                }
                            },
                            saving = isSaving,
                            footer = stringResource(R.string.api_empty_add_footer),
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
                        )
                    }
                }
            } else if (configs.isNotEmpty()) {
                item(key = "configs-header") {
                    LiuliSectionHeaderWithPill(
                        title = stringResource(R.string.api_saved_section_count, configs.size),
                        actionLabel = "+ ${stringResource(R.string.api_add_config)}",
                        onAction = openAddSheet,
                    )
                }
                itemsIndexed(configs, key = { _, it -> it.uuid }) { idx, cfg ->
                    val bottomGap = if (idx == configs.lastIndex) LiuliPageGeometry.groupGap else 12.dp
                    LiuliApiConfigCard(
                        cfg = cfg, isDetecting = cfg.uuid in detecting, isUndetermined = cfg.uuid in undetermined,
                        balance = balances[cfg.uuid],
                        functionNames = ApiFunctionRouter.assignedFunctionDisplayNames(assignments, cfg.uuid, cfg.isActive),
                        onActivate = { onActivate(cfg.uuid) }, onEdit = { onEditConfig(cfg.uuid) },
                        onClone = { onClone(cfg.uuid) }, onExportQr = { onExportQr(cfg.uuid) },
                        onRedetect = { localNetGate.requestIfNeeded(cfg.baseURL) { onRedetect(cfg.uuid) } },
                        onRefreshBalance = { localNetGate.requestIfNeeded(cfg.baseURL) { onRefreshBalance(cfg.uuid) } },
                        onDelete = { pendingDeleteUuid = cfg.uuid },
                        modifier = Modifier.padding(start = LiuliPageGeometry.gutter, end = LiuliPageGeometry.gutter, bottom = bottomGap),
                    )
                }
                item(key = "quick-assign") {
                    LiuliApiFunctionQuickAssignCard(
                        configs = configs, activeConfig = activeConfig, assignments = assignments,
                        chatVisionHint = chatVisionHint, imageVisionHint = imageVisionHint,
                        onSelectGroup = onSelectGroup, onOpenFullTable = onOpenApiFunctions,
                        onPickGroup = { pickerTarget = ApiModelPickerTarget.Group(it) },
                        modifier = Modifier.padding(horizontal = LiuliPageGeometry.gutter),
                    )
                }
                item(key = "cache-saver") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter)) {
                        LiuliGroup(header = stringResource(R.string.api_section_cache_saver)) {
                            LiuliToggleRow(
                                title = stringResource(R.string.pm_saver_title),
                                subtitle = stringResource(R.string.pm_saver_subtitle),
                                icon = AppSaverIcons.Yen, tileColor = LiuliTileTone.Gold,
                                checked = cacheSaverEnabled, divider = false,
                                onCheckedChange = onCacheSaverChange,
                            )
                        }
                    }
                }
            }
        }
        LiuliSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))

        pickerTarget?.let { target ->
            val validUuids = remember(configs) { configs.map { it.uuid }.toSet() }
            val state = resolveGroupSelection(target.group, assignments, validUuids)
            LiuliApiModelPickerSheet(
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
            LiuliApiConfigAddSheet(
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
            LiuliModelCatalogSheet(
                catalogState = modelCatalogState, selectedModelId = draft.model,
                onRefresh = { localNetGate.requestIfNeeded(draft.baseUrl) { onFetchModels(draft.provider, draft.baseUrl, draft.apiKey) } },
                onPickModel = { draft = draft.copy(model = it) },
                onDismiss = { showInlineCatalogSheet = false },
            )
        }
        pendingDeleteUuid?.let { uuid ->
            val cfg = configs.firstOrNull { it.uuid == uuid }
            if (cfg == null) pendingDeleteUuid = null
            else LiuliDialog(
                onDismissRequest = { pendingDeleteUuid = null },
                title = stringResource(R.string.settings_api_delete_confirm_title),
                body = stringResource(R.string.settings_api_delete_confirm_body, "${cfg.providerName} · ${cfg.modelName}"),
                confirmText = stringResource(R.string.action_delete), confirmDanger = true,
                dismissText = stringResource(R.string.action_cancel),
                onConfirm = { onDelete(cfg); pendingDeleteUuid = null },
            )
        }
        exportPayload?.let { LiuliExportQrDialog(payload = it, onDismiss = onDismissExportQr) }
        LiuliLocalNetworkPermissionDialog(localNetGate)
    }
}

@Composable
private fun LiuliSectionHeaderWithPill(title: String, actionLabel: String, onAction: () -> Unit) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = LiuliPageGeometry.gutter + 4.dp,
                end = LiuliPageGeometry.gutter,
                top = LiuliPageGeometry.titleGap,
                bottom = 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = AppTypography.bodyEmphasis, color = colors.text.primary, modifier = Modifier.semantics { heading() })
        Box(
            modifier = Modifier
                .liuliTouchHeight()
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { haptics.light(); onAction() },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text = actionLabel, style = AppTypography.label, color = colors.accent.onContainer,
                modifier = Modifier
                    .clip(HEADER_PILL_SHAPE)
                    .background(colors.accent.container)
                    .indication(interaction, LocalIndication.current)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
