package com.situ.aichat.ui.liuli.onboarding

import androidx.compose.runtime.Composable
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.liuli.designsystem.LocalAppSkin
import com.situ.aichat.ui.onboarding.EulaScreen
import com.situ.aichat.ui.onboarding.OnboardingScreen

/** 首启用户协议页双脸分派：琉璃走 [LiuliEulaScreen]，暖陶原样走 [EulaScreen]。 */
@Composable
fun SkinnedEulaScreen(onAccept: () -> Unit) {
    when (LocalAppSkin.current) {
        AppSkin.LIULI -> LiuliEulaScreen(onAccept = onAccept)
        AppSkin.CLAY -> EulaScreen(onAccept = onAccept)
    }
}

/** 首启欢迎引导双脸分派：琉璃走 [LiuliOnboardingScreen]，暖陶原样走 [OnboardingScreen]。 */
@Composable
fun SkinnedOnboardingScreen(onComplete: () -> Unit) {
    when (LocalAppSkin.current) {
        AppSkin.LIULI -> LiuliOnboardingScreen(onComplete = onComplete)
        AppSkin.CLAY -> OnboardingScreen(onComplete = onComplete)
    }
}
