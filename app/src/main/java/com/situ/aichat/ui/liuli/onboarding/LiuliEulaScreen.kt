package com.situ.aichat.ui.liuli.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppFeatureIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.Palette
import com.situ.aichat.ui.liuli.designsystem.LiuliAmbientBackground
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.designsystem.liuliToneFill
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.liuli.glass.LocalLiuliGlassThick
import com.situ.aichat.ui.liuli.page.LiuliBottomScrollEdge
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliTopScrollEdge
import com.situ.aichat.ui.onboarding.agreementSections
import com.situ.aichat.ui.theme.LocalIsDarkTheme

internal const val LIULI_EULA_SCREEN_TAG = "liuli_eula_screen"
internal const val LIULI_EULA_LIST_TAG = "liuli_eula_list"

/**
 * 首启用户协议页（琉璃脸·Haze 2.1 卷一 §4.4）：晨光柔晕底 + 顶底渐进模糊带 + 独立半透明条款卡 + 固定双钮底栏。
 *
 * 条款数组单源复用 [agreementSections]；`LazyColumn` 保持头部 + 9 独立条款 + 尾项（总 11 项），
 * 与 `baselineprofile` `Journeys.dismissFirstRunGates` 的滚底解锁机制 100% 同构；滚到底后永久锁存
 * `hasReachedBottom`（`rememberSaveable` 跨转屏保活）。
 */
@Composable
fun LiuliEulaScreen(onAccept: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val listState = rememberLazyListState()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount > 0 && last != null && last.index >= info.totalItemsCount - 1
        }
    }
    var hasReachedBottom by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(atBottom) { if (atBottom) hasReachedBottom = true }
    var showDecline by remember { mutableStateOf(false) }

    LiuliGlassHost(
        modifier = Modifier.fillMaxSize().testTag(LIULI_EULA_SCREEN_TAG),
        content = {
            LiuliAmbientBackground(Modifier.matchParentSize())
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .contentMaxWidth()
                    .testTag(LIULI_EULA_LIST_TAG),
                contentPadding = PaddingValues(
                    start = LiuliPageGeometry.gutter,
                    end = LiuliPageGeometry.gutter,
                    top = statusBarTop + 20.dp,
                    bottom = navBarBottom + 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") { LiuliEulaHeader() }
                items(agreementSections, key = { it.first }) { (number, titleRes, bodyRes) ->
                    LiuliEulaSectionCard(number = number, titleRes = titleRes, bodyRes = bodyRes, dark = dark)
                }
                item(key = "footer-spacer") { Spacer(Modifier.height(16.dp)) }
            }
        },
        overlay = {
            LiuliTopScrollEdge(statusBarTop = statusBarTop, belowStatus = 24.dp)
            LiuliBottomScrollEdge(navBarBottom = navBarBottom, aboveNav = 84.dp)
            // 复核 R1 🔴-1：底栏「不同意」玻璃钮压在滚动条款正文之上，通透档 clear 折射会把身后正文弯折放大、
            // 与按钮字打架（09b_liuli_eula_bottom.png）；开启 LocalLiuliGlassThick 走 regular 柔糊 + 加厚白衬。
            CompositionLocalProvider(LocalLiuliGlassThick provides true) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .contentMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = LiuliPageGeometry.gutter, end = LiuliPageGeometry.gutter, top = 12.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LiuliButton(
                        onClick = { showDecline = true },
                        style = LiuliButtonStyle.Glass,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.agreement_decline_button)) }

                    LiuliButton(
                        onClick = onAccept,
                        style = LiuliButtonStyle.Prominent,
                        enabled = hasReachedBottom,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.agreement_accept_button)) }
                }
            }
        },
    )

    if (showDecline) {
        LiuliDialog(
            onDismissRequest = { showDecline = false },
            title = stringResource(R.string.agreement_decline_title),
            body = stringResource(R.string.agreement_decline_message),
            confirmText = stringResource(R.string.agreement_decline_ok),
            onConfirm = { showDecline = false },
        )
    }
}

@Composable
private fun LiuliEulaHeader() {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .liuliToneFill(LiuliTileTone.Lilac, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AppFeatureIcons.Diary,
                contentDescription = null,
                tint = Palette.White,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.agreement_title),
            style = AppTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.text.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.agreement_subtitle),
            style = AppTypography.listPreview,
            color = colors.text.secondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LiuliEulaSectionCard(number: String, titleRes: Int, bodyRes: Int, dark: Boolean) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liuliCardMaterial(LiuliShapes.medium, dark)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "$number. ${stringResource(titleRes)}",
            style = AppTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text.primary,
        )
        Text(
            text = stringResource(bodyRes),
            style = AppTypography.listPreview,
            color = colors.text.secondary,
        )
    }
}
