package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.pet.PetPortraitAvatar

/**
 * 琉璃 2.0 脸专属萌宠聊天气泡（卷三 §4.2 · 零 import 暖陶组件）：
 * 琉璃玻璃材质卡身叠加轻柔强调色洗底 + 24dp 3D 宠物圆头与爪印署名；单击直达宠物主屏，长按出琉璃沉浸菜单。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LiuliPetChatBubble(
    text: String,
    pet: CharacterPetEntity?,
    maxWidth: Dp,
    onOpenPet: (() -> Unit)?,
    onLongClick: () -> Unit,
    a11yDescription: String?,
) {
    val colors = AppTheme.colors
    val dark = colors.isDark
    val openLabel = stringResource(R.string.pet_chat_bubble_open_a11y)
    val petName = pet?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.pet_chat_bubble_fallback_name)

    Column(
        modifier = Modifier
            .widthIn(max = minOf(maxWidth, 268.dp))
            .liuliCardMaterial(LiuliShapes.medium, dark)
            .background(colors.accent.container.copy(alpha = if (dark) 0.18f else 0.24f))
            .combinedClickable(
                onClick = { onOpenPet?.invoke() },
                onLongClick = onLongClick,
                onClickLabel = openLabel,
            )
            .then(
                if (a11yDescription != null) {
                    Modifier.semantics(mergeDescendants = true) { contentDescription = a11yDescription }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pet != null) {
                PetPortraitAvatar(pet = pet, size = 24.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(colors.accent.container),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "🐾", fontSize = 12.sp)
                }
            }
            Text(
                text = "$petName · 🐾",
                style = AppTypography.caption,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = text,
            style = AppTypography.secondary,
            color = LiuliTheme.onGlass.primary,
        )
    }
}
