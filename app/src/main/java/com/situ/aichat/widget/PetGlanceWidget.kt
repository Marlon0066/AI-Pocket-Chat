package com.situ.aichat.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.situ.aichat.R
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.pet.PetCareService
import com.situ.aichat.pet.PetWidgetData
import com.situ.aichat.pet.PetWidgetMood
import com.situ.aichat.pet.toPetWidgetData
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalTime

/**
 * 宠物状态拍立得小组件（卷三 §4.5）：带昼夜微光与暖白拍立得相纸框的高清 3D 桌宠窗，
 * 展示软萌近况或 TA 的共育留痕，中号彻底移除生硬进度条、改精简软状态轻标与快捷互动钮。
 */
class PetGlanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SMALL_SIZE, MEDIUM_SIZE))

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface PetWidgetDeps {
        fun petRepository(): PetRepository
        fun settingsRepository(): SettingsRepository
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = EntryPointAccessors.fromApplication(context, PetWidgetDeps::class.java)
        val data = pickWidgetPet(deps.petRepository(), deps.settingsRepository())
        val bitmap = data?.let { loadPetWidgetBitmap(context, it) }
        val phaseTint = dayPhaseTint(LocalTime.now().hour)
        provideContent {
            GlanceTheme {
                when {
                    data == null -> NoPetContent(context)
                    LocalSize.current.width >= MEDIUM_THRESHOLD -> PetMediumContent(context, data, bitmap, phaseTint)
                    else -> PetSmallContent(context, data, bitmap, phaseTint)
                }
            }
        }
    }

    private suspend fun pickWidgetPet(repo: PetRepository, settingsRepo: SettingsRepository): PetWidgetData? {
        val pets = repo.getAll()
        if (pets.isEmpty()) return null
        val pet = pets.maxByOrNull { it.lastInteractionDate ?: it.adoptedDate } ?: return null
        val settings = settingsRepo.getAppSettings()
        return PetCareService.applyDecay(pet, settings).toPetWidgetData()
    }

    companion object {
        private val SMALL_SIZE = DpSize(110.dp, 110.dp)
        private val MEDIUM_SIZE = DpSize(250.dp, 110.dp)
        private val MEDIUM_THRESHOLD = 200.dp

        /** 昼夜微光底色（纯函数，单测锁定 4 时段）：清晨 / 午后 / 日落 / 深夜。 */
        internal fun dayPhaseTint(hour: Int): Color = when (hour) {
            in 6..10 -> Color(0x22FFD59A)
            in 11..16 -> Color(0x1CFFE4B8)
            in 17..20 -> Color(0x26FF9E7D)
            else -> Color(0x2E5C6BC0)
        }
    }
}

// MARK: - 小号布局（拍立得相纸框 + 宠物名 + 单行软萌近况）

@Composable
private fun PetSmallContent(context: Context, data: PetWidgetData, bitmap: Bitmap?, phaseTint: Color) {
    WidgetSurface(
        onBodyClick = actionStartActivity(PetWidgetIntents.openPetDetail(context, data.characterUuid)),
        tint = phaseTint,
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PolaroidPetFrame(bitmap, 56.dp)
            Spacer(GlanceModifier.height(3.dp))
            Text(
                text = data.petName,
                maxLines = 1,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
            )
            Text(
                text = displaySubtitle(context, data),
                maxLines = 1,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

// MARK: - 中号布局（拍立得相纸框 + 名字/近况或共育留痕/软状态轻标 + 圆润互动钮）

@Composable
private fun PetMediumContent(context: Context, data: PetWidgetData, bitmap: Bitmap?, phaseTint: Color) {
    val statSummary = buildString {
        append(context.getString(R.string.pet_widget_stat_satiety))
        append((100 - data.hunger).coerceIn(0, 100))
        append(" · ")
        append(context.getString(R.string.pet_widget_stat_clean))
        append(data.cleanliness.coerceIn(0, 100))
        append(" · ")
        append(context.getString(R.string.pet_widget_stat_mood))
        append(data.happiness.coerceIn(0, 100))
    }
    WidgetSurface(
        onBodyClick = actionStartActivity(PetWidgetIntents.openPetDetail(context, data.characterUuid)),
        tint = phaseTint,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PolaroidPetFrame(bitmap, 74.dp)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = data.petName,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = displaySubtitle(context, data),
                    maxLines = 2,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                )
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    text = statSummary,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 10.sp,
                    ),
                )
            }
            Spacer(GlanceModifier.width(8.dp))
            PetActionArea(context, data)
        }
    }
}

@Composable
private fun PetActionArea(context: Context, data: PetWidgetData) {
    if (data.isWalking) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🚶", style = TextStyle(fontSize = 16.sp))
            Text(
                text = context.getString(R.string.pet_widget_walking_now),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 9.sp),
            )
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ActionButton(
                emoji = "🍖",
                a11y = context.getString(R.string.pet_widget_action_feed_a11y),
                onClick = actionStartActivity(PetWidgetIntents.openPetAction(context, data.characterUuid, PetWidgetIntents.ACTION_FEED)),
            )
            Spacer(GlanceModifier.height(6.dp))
            ActionButton(
                emoji = "🤚",
                a11y = context.getString(R.string.pet_widget_action_pet_a11y),
                onClick = actionStartActivity(PetWidgetIntents.openPetAction(context, data.characterUuid, PetWidgetIntents.ACTION_PET)),
            )
        }
    }
}

// MARK: - 无宠物

@Composable
private fun NoPetContent(context: Context) {
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(GlanceTheme.colors.widgetBackground).cornerRadius(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🐾", style = TextStyle(fontSize = 26.sp, textAlign = TextAlign.Center))
            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = context.getString(R.string.pet_widget_no_pet),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
            )
        }
    }
}

// MARK: - 复用片段

/** 主题底色 + 昼夜微光层 + 整块点击区（深浅皆可读）。 */
@Composable
private fun WidgetSurface(onBodyClick: Action, tint: Color, content: @Composable () -> Unit) {
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground).cornerRadius(16.dp).clickable(onBodyClick),
    ) {
        Box(GlanceModifier.fillMaxSize().background(tint)) {}
        content()
    }
}

/** 暖白拍立得相纸框（下白边略厚模拟真实相纸），内置 3D 证件照或回退爪印。 */
@Composable
private fun PolaroidPetFrame(bitmap: Bitmap?, frameSize: Dp) {
    Box(
        modifier = GlanceModifier
            .size(frameSize)
            .cornerRadius(12.dp)
            .background(POLAROID_PAPER)
            .padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize().cornerRadius(8.dp),
            )
        } else {
            Text("🐾", style = TextStyle(fontSize = 26.sp, textAlign = TextAlign.Center))
        }
    }
}

@Composable
private fun ActionButton(emoji: String, a11y: String, onClick: Action) {
    Box(
        modifier = GlanceModifier
            .size(36.dp)
            .cornerRadius(18.dp)
            .background(GlanceTheme.colors.secondaryContainer)
            .semantics { contentDescription = a11y }
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(emoji, style = TextStyle(fontSize = 16.sp))
    }
}

/** 近况副标优先级：散步中优先 → 近 24h 共育纸条 → 软状态短句 → 心情兜底。 */
internal fun displaySubtitle(context: Context, data: PetWidgetData): String =
    if (data.isWalking) {
        context.getString(R.string.pet_widget_mood_walking)
    } else {
        data.coParentSnippet.takeIf { it.isNotBlank() }
            ?: data.statusHeadline.takeIf { it.isNotBlank() }
            ?: context.getString(data.mood.labelRes())
    }

private val POLAROID_PAPER = Color(0xFFFDFBF7)

private fun PetWidgetMood.labelRes(): Int = when (this) {
    PetWidgetMood.WALKING -> R.string.pet_widget_mood_walking
    PetWidgetMood.HUNGRY -> R.string.pet_widget_mood_hungry
    PetWidgetMood.DIRTY -> R.string.pet_widget_mood_dirty
    PetWidgetMood.HAPPY -> R.string.pet_widget_mood_happy
    PetWidgetMood.SAD -> R.string.pet_widget_mood_sad
    PetWidgetMood.CALM -> R.string.pet_widget_mood_calm
}
