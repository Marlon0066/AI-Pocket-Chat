package com.situ.aichat.ui.story

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.model.UserStoryTemplatePayload
import com.situ.aichat.story.StoryChapterLength
import com.situ.aichat.story.StoryCreationCatalog

/** 三个封闭枚举字段（单选弹窗，卷三去除聊天影响）。 */
internal enum class HubCreativeChoice { STYLE, PERSON, LENGTH }

/** 三个自由文本字段（[StoryTextEditorSheet]）。 */
internal enum class HubCreativeTextField(val titleRes: Int, val placeholderRes: Int) {
    GENRE(R.string.story_settings_genre_row, R.string.story_settings_genre_placeholder),
    WORLD(R.string.story_field_world_title, R.string.story_field_world_placeholder),
    PLOT(R.string.story_field_plot_title, R.string.story_field_plot_placeholder),
}

internal sealed interface StoryCreativeTarget {
    data class Choice(val choice: HubCreativeChoice) : StoryCreativeTarget
    data class Text(val field: HubCreativeTextField) : StoryCreativeTarget
}

internal data class StoryCreativeRow(@StringRes val titleRes: Int, val value: String, val target: StoryCreativeTarget)

/** 创作设定六行（卷三精简：去聊天影响程度）。 */
@Composable
internal fun storyCreativeRows(d: StorySettingsDraft): List<StoryCreativeRow> {
    val unfilled = stringResource(R.string.story_create_unfilled)
    return listOf(
        StoryCreativeRow(R.string.story_settings_genre_row, d.genre.ifBlank { unfilled }, StoryCreativeTarget.Text(HubCreativeTextField.GENRE)),
        StoryCreativeRow(R.string.story_settings_style_row, d.writingStyle.ifBlank { unfilled }, StoryCreativeTarget.Choice(HubCreativeChoice.STYLE)),
        StoryCreativeRow(R.string.story_settings_person_row, narrativeName(d.narrativePerson), StoryCreativeTarget.Choice(HubCreativeChoice.PERSON)),
        StoryCreativeRow(R.string.story_settings_field_length, chapterLengthName(chapterLengthOf(d.chapterLengthPreference)), StoryCreativeTarget.Choice(HubCreativeChoice.LENGTH)),
        StoryCreativeRow(R.string.story_settings_world_row, creativeRowSummary(d.worldSetting, unfilled), StoryCreativeTarget.Text(HubCreativeTextField.WORLD)),
        StoryCreativeRow(R.string.story_settings_plot_row, creativeRowSummary(d.plotDirection, unfilled), StoryCreativeTarget.Text(HubCreativeTextField.PLOT)),
    )
}

internal data class StoryChoiceOption(val label: String, val selected: Boolean, val onSelect: () -> Unit)

internal data class StoryChoiceSpec(val title: String, val options: List<StoryChoiceOption>)

/** 三个单选弹窗的规格（文风 / 人称 / 章长 5 档）。 */
@Composable
internal fun storyCreativeChoiceSpec(
    choice: HubCreativeChoice,
    d: StorySettingsDraft,
    update: ((StorySettingsDraft) -> StorySettingsDraft) -> Unit,
): StoryChoiceSpec = when (choice) {
    HubCreativeChoice.STYLE -> StoryChoiceSpec(
        stringResource(R.string.story_settings_style_row),
        StoryCreationCatalog.writingStyles.map { v -> StoryChoiceOption(v, v == d.writingStyle) { update { it.copy(writingStyle = v) } } },
    )
    HubCreativeChoice.PERSON -> StoryChoiceSpec(
        stringResource(R.string.story_settings_person_row),
        storyNarrativeOptions.map { v -> StoryChoiceOption(narrativeName(v), v == d.narrativePerson) { update { it.copy(narrativePerson = v) } } },
    )
    HubCreativeChoice.LENGTH -> StoryChoiceSpec(
        stringResource(R.string.story_settings_field_length),
        StoryChapterLength.entries.map { v ->
            StoryChoiceOption(chapterLengthName(v), v == chapterLengthOf(d.chapterLengthPreference)) { update { it.copy(chapterLengthPreference = v.words) } }
        },
    )
}

/** 三个自由文本字段的弹层规格。 */
@Composable
internal fun storyCreativeTextSpec(
    field: HubCreativeTextField,
    d: StorySettingsDraft,
    update: ((StorySettingsDraft) -> StorySettingsDraft) -> Unit,
): StoryTextSheetSpec = StoryTextSheetSpec(
    title = stringResource(field.titleRes),
    subtitle = when (field) {
        HubCreativeTextField.GENRE -> stringResource(R.string.story_settings_genre_sub, StoryCreationCatalog.genres.joinToString(" / "))
        else -> null
    },
    placeholder = stringResource(field.placeholderRes),
    initialText = when (field) {
        HubCreativeTextField.GENRE -> d.genre
        HubCreativeTextField.WORLD -> d.worldSetting
        HubCreativeTextField.PLOT -> d.plotDirection
    },
    maxLength = null,
    fillDefaultLabel = null,
    fillDefault = null,
    onConfirm = { value ->
        update {
            when (field) {
                HubCreativeTextField.GENRE -> it.copy(genre = value.trim())
                HubCreativeTextField.WORLD -> it.copy(worldSetting = value)
                HubCreativeTextField.PLOT -> it.copy(plotDirection = value)
            }
        }
    },
)

/** 存模板到顶判据。 */
internal fun storyTemplateAtLimit(templateCount: Int): Boolean = templateCount >= UserStoryTemplatePayload.MAX_USER_TEMPLATES
