package com.situ.aichat.ui.pet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.petNeedHeadline
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 升级版「成长与共育手账」4 分段抽屉（暖陶与琉璃共用，全走 AppTheme token）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PetDetailSheet(
    pet: CharacterPetEntity,
    trends: PetStatusTrends,
    onDismiss: () -> Unit,
    characterName: String = "",
    initialTab: PetJournalTab = PetJournalTab.OVERVIEW,
    onCoParentTabViewed: () -> Unit = {},
) {
    val colors = AppTheme.colors
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    LaunchedEffect(selectedTab) {
        if (selectedTab == PetJournalTab.CO_PARENT) onCoParentTabViewed()
    }
    val overviewLabel = stringResource(R.string.pet_journal_overview_tab)
    val coParentLabel = stringResource(R.string.pet_coparent_tab)
    val postcardsLabel = stringResource(R.string.pet_journal_postcards_tab)
    val stampsLabel = stringResource(R.string.pet_journal_stamps_tab)

    AppSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenGutter)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${pet.name}的成长手账", style = AppTypography.titleSmall, color = colors.text.primary)
            val need = petNeedHeadline(pet)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(need.emoji, fontSize = 18.sp)
                Text(
                    need.headline,
                    style = AppTypography.secondary,
                    fontWeight = FontWeight.Medium,
                    color = if (need.action != null) colors.accent.text else colors.text.secondary,
                )
            }
            AppSegmentedControl(
                options = PetJournalTab.entries,
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.fillMaxWidth(),
                label = { tab ->
                    when (tab) {
                        PetJournalTab.OVERVIEW -> overviewLabel
                        PetJournalTab.CO_PARENT -> coParentLabel
                        PetJournalTab.POSTCARDS -> postcardsLabel
                        PetJournalTab.STAMPS -> stampsLabel
                    }
                },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selectedTab) {
                    PetJournalTab.OVERVIEW -> PetJournalOverviewSection(pet, trends, characterName)
                    PetJournalTab.CO_PARENT -> PetJournalCoParentSection(pet)
                    PetJournalTab.POSTCARDS -> PetJournalPostcardsSection(pet)
                    PetJournalTab.STAMPS -> PetJournalStampsSection(pet)
                }
            }
        }
    }
}
