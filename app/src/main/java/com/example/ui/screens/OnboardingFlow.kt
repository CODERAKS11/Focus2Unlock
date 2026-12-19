package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ui.FocusUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private val SETUP_MAX_CUMULATIVE = listOf(15, 20, 30, 45, 60)
private val SETUP_RATIO_OPTIONS = listOf(5, 6, 7, 8, 9, 10)

private data class GuideSlideSpec(
    @DrawableRes val imageRes: Int,
    @StringRes val imageCdRes: Int,
    @StringRes val badgeRes: Int,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int,
    @StringRes val chipRes: Int,
    val slideIndex: Int
)

private val GUIDE_SLIDES = listOf(
    GuideSlideSpec(
        imageRes = R.drawable.img_flip_guide,
        imageCdRes = R.string.cd_flip_guide_image,
        badgeRes = R.string.onboarding_slide_1_badge,
        titleRes = R.string.onboarding_slide_1_title,
        descRes = R.string.onboarding_slide_1_desc,
        chipRes = R.string.onboarding_slide_1_chip,
        slideIndex = 0
    ),
    GuideSlideSpec(
        imageRes = R.drawable.img_guide_reward_bank,
        imageCdRes = R.string.cd_guide_reward_bank,
        badgeRes = R.string.onboarding_slide_2_badge,
        titleRes = R.string.onboarding_slide_2_title,
        descRes = R.string.onboarding_slide_2_desc,
        chipRes = R.string.onboarding_slide_2_chip,
        slideIndex = 1
    ),
    GuideSlideSpec(
        imageRes = R.drawable.img_guide_exam_streak,
        imageCdRes = R.string.cd_guide_exam_streak,
        badgeRes = R.string.onboarding_slide_3_badge,
        titleRes = R.string.onboarding_slide_3_title,
        descRes = R.string.onboarding_slide_3_desc,
        chipRes = R.string.onboarding_slide_3_chip,
        slideIndex = 2
    )
)

@Composable
fun OnboardingFlow(
    uiState: FocusUiState,
    isInitialSetup: Boolean,
    onSetMaxCumulativeReward: (Int) -> Unit,
    onSetRewardRatioDenominator: (Int) -> Unit,
    onOpenBlockedApps: () -> Unit,
    onGrantUsageStats: () -> Unit,
    onGrantOverlay: () -> Unit,
    onEnableLockAdmin: () -> Unit,
    onGrantWebFilter: () -> Unit,
    onSetNotifications: (Boolean) -> Unit,
    onNotificationsDenied: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalPages = if (isInitialSetup) GUIDE_SLIDES.size + 1 else GUIDE_SLIDES.size
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { totalPages })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onSetNotifications(true) else onNotificationsDenied()
    }

    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED && uiState.settings.notificationsEnabled
    } else {
        uiState.settings.notificationsEnabled
    }

    BackHandler {
        if (pagerState.currentPage > 0) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        } else {
            onFinish()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "onboarding_ambiance")
    val haloBreath by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_breath"
    )
    val driftShift by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "drift_shift"
    )

    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .testTag("onboarding_flow_root")
    ) {
        // Ambient breathing light halos behind content
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val amberCenter = Offset(w * (0.28f + 0.08f * driftShift), h * 0.22f)
            val sageCenter = Offset(w * (0.76f - 0.06f * driftShift), h * 0.42f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primary.copy(alpha = 0.16f), Color.Transparent),
                    center = amberCenter,
                    radius = w * 0.65f * haloBreath
                ),
                center = amberCenter,
                radius = w * 0.65f * haloBreath
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondary.copy(alpha = 0.12f), Color.Transparent),
                    center = sageCenter,
                    radius = w * 0.55f * (2f - haloBreath)
                ),
                center = sageCenter,
                radius = w * 0.55f * (2f - haloBreath)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Top bar with brand emblem + Skip button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_f2u),
                        contentDescription = stringResource(R.string.cd_app_emblem),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (pagerState.currentPage < totalPages - 1) {
                    TextButton(
                        onClick = {
                            if (isInitialSetup) {
                                scope.launch { pagerState.animateScrollToPage(totalPages - 1) }
                            } else {
                                onFinish()
                            }
                        },
                        modifier = Modifier.testTag("onboarding_skip_button")
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_skip),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Spacer(Modifier.height(48.dp))
                }
            }

            // Main animated pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val pageOffset = (
                    (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                ).absoluteValue.coerceIn(0f, 1f)

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = lerp(1f, 0.35f, pageOffset)
                            val scale = lerp(1f, 0.92f, pageOffset)
                            scaleX = scale
                            scaleY = scale
                            translationY = lerp(0f, 28f, pageOffset)
                        }
                ) {
                    if (page < GUIDE_SLIDES.size) {
                        AnimatedGuideSlide(
                            slide = GUIDE_SLIDES[page],
                            isActive = pagerState.currentPage == page
                        )
                    } else {
                        InitialSetupPage(
                            uiState = uiState,
                            notificationsGranted = notificationsGranted,
                            onSetMaxCumulativeReward = onSetMaxCumulativeReward,
                            onSetRewardRatioDenominator = onSetRewardRatioDenominator,
                            onOpenBlockedApps = onOpenBlockedApps,
                            onGrantUsageStats = onGrantUsageStats,
                            onGrantOverlay = onGrantOverlay,
                            onEnableLockAdmin = onEnableLockAdmin,
                            onGrantWebFilter = onGrantWebFilter,
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val already = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (already) onSetNotifications(true)
                                    else notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onSetNotifications(true)
                                }
                            }
                        )
                    }
                }
            }

            // Bottom indicator dots + primary pill button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(totalPages) { idx ->
                        val active = pagerState.currentPage == idx
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 28.dp else 8.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "indicator_width"
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(
                                    if (active) primary else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                val isLastPage = pagerState.currentPage == totalPages - 1
                Button(
                    onClick = {
                        if (isLastPage) {
                            onFinish()
                        } else {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLastPage && isInitialSetup) secondary else primary,
                        contentColor = if (isLastPage && isInitialSetup) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag(if (isLastPage) "guide_got_it_button" else "onboarding_next_button")
                ) {
                    AnimatedContent(
                        targetState = Pair(isLastPage, isInitialSetup),
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                        label = "cta_label"
                    ) { (last, setup) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    last && setup -> stringResource(R.string.onboarding_finish)
                                    last -> stringResource(R.string.action_got_it)
                                    else -> stringResource(R.string.onboarding_next)
                                },
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (!last) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedGuideSlide(
    slide: GuideSlideSpec,
    isActive: Boolean
) {
    val infinite = rememberInfiniteTransition(label = "slide_${slide.slideIndex}")
    val kenBurnsScale by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ken_burns"
    )
    val tiltAngle by infinite.animateFloat(
        initialValue = -18f,
        targetValue = 180f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flip_demo_angle"
    )
    val bankFill by infinite.animateFloat(
        initialValue = 0.15f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bank_fill_demo"
    )
    val pulseScale by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "streak_pulse"
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(6.dp))

        // Hero visual card with soft ambient glow border and vignette fade
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3.15f)
                .clip(RoundedCornerShape(28.dp))
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.45f),
                            Color.Transparent,
                            secondary.copy(alpha = 0.35f)
                        )
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
        ) {
            Image(
                painter = painterResource(id = slide.imageRes),
                contentDescription = stringResource(slide.imageCdRes),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = kenBurnsScale
                        scaleY = kenBurnsScale
                    }
            )

            // Bottom gradient scrim for seamless luxury blend
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xCC0E0F12)
                            )
                        )
                    )
            )

            // Live animated micro-widget floating inside each hero visual
            when (slide.slideIndex) {
                0 -> {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xD816181D),
                        border = BorderStroke(1.dp, primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenRotation,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { rotationZ = tiltAngle }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(slide.chipRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFF2EFEA)
                            )
                        }
                    }
                }
                1 -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xDF16181D),
                        border = BorderStroke(1.dp, secondary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(slide.chipRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFBCEAD8)
                                )
                                Text(
                                    text = "${(bankFill * 30).toInt()}m / 30m",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = primary
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { bankFill },
                                color = secondary,
                                trackColor = Color(0xFF282C35),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }
                else -> {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xD816181D),
                        border = BorderStroke(1.dp, primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer {
                                        scaleX = pulseScale
                                        scaleY = pulseScale
                                    }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(slide.chipRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFF2EFEA)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))

        AnimatedVisibility(
            visible = isActive,
            enter = fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 4 }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(slide.badgeRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = stringResource(slide.titleRes),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = stringResource(slide.descRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun InitialSetupPage(
    uiState: FocusUiState,
    notificationsGranted: Boolean,
    onSetMaxCumulativeReward: (Int) -> Unit,
    onSetRewardRatioDenominator: (Int) -> Unit,
    onOpenBlockedApps: () -> Unit,
    onGrantUsageStats: () -> Unit,
    onGrantOverlay: () -> Unit,
    onEnableLockAdmin: () -> Unit,
    onGrantWebFilter: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    val settings = uiState.settings
    val blockedCount = uiState.blockedApps.count { it.isBlocked }
    val sampleRewardSec = (25 * 60) / settings.rewardRatioDenominator.coerceIn(5, 10)
    val sampleRewardLabel = if (sampleRewardSec % 60 == 0) {
        "${sampleRewardSec / 60}m"
    } else {
        "${sampleRewardSec / 60}m ${sampleRewardSec % 60}s"
    }

    LaunchedEffect(Unit) { /* triggers smooth initial composition */ }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Text(
                text = stringResource(R.string.onboarding_setup_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.onboarding_setup_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.onboarding_setup_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(18.dp))

        // Reward Rules Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.settings_max_cumulative_reward),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    SETUP_MAX_CUMULATIVE.forEach { mins ->
                        FilterChip(
                            selected = settings.maxCumulativeRewardMinutes == mins,
                            onClick = { onSetMaxCumulativeReward(mins) },
                            label = {
                                Text(
                                    text = "${mins}m",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("setup_max_bank_$mins")
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.settings_reward_ratio),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.settings_reward_ratio_desc,
                        settings.rewardRatioDenominator,
                        sampleRewardLabel
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    SETUP_RATIO_OPTIONS.forEach { denom ->
                        FilterChip(
                            selected = settings.rewardRatioDenominator == denom,
                            onClick = { onSetRewardRatioDenominator(denom) },
                            label = {
                                Text(
                                    text = "1/$denom",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("setup_ratio_$denom")
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Blocked Social Apps Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.onboarding_setup_apps_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (blockedCount > 0) {
                            stringResource(R.string.onboarding_setup_apps_count, blockedCount)
                        } else {
                            stringResource(R.string.onboarding_setup_apps_none)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onOpenBlockedApps,
                    shape = CircleShape,
                    modifier = Modifier.testTag("setup_choose_apps_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_choose),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Permissions Checklist Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_setup_permissions_title).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )

                SetupPermissionRow(
                    icon = Icons.Rounded.QueryStats,
                    title = stringResource(R.string.onboarding_perm_usage_title),
                    subtitle = stringResource(R.string.onboarding_perm_usage_desc),
                    granted = uiState.hasUsageStatsAccess,
                    onGrant = onGrantUsageStats,
                    testTag = "setup_grant_usage_button"
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                SetupPermissionRow(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.onboarding_perm_overlay_title),
                    subtitle = stringResource(R.string.onboarding_perm_overlay_desc),
                    granted = uiState.hasOverlayPermission,
                    onGrant = onGrantOverlay,
                    testTag = "setup_grant_overlay_button"
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                SetupPermissionRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.onboarding_perm_admin_title),
                    subtitle = stringResource(R.string.onboarding_perm_admin_desc),
                    granted = uiState.hasLockAdminPermission,
                    onGrant = onEnableLockAdmin,
                    testTag = "setup_grant_admin_button"
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                SetupPermissionRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = stringResource(R.string.onboarding_perm_notif_title),
                    subtitle = stringResource(R.string.onboarding_perm_notif_desc),
                    granted = notificationsGranted,
                    onGrant = onRequestNotifications,
                    testTag = "setup_grant_notif_button"
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                SetupPermissionRow(
                    icon = Icons.Rounded.Policy,
                    title = stringResource(R.string.onboarding_perm_web_title),
                    subtitle = stringResource(R.string.onboarding_perm_web_desc),
                    granted = uiState.hasWebFilterAccess,
                    onGrant = onGrantWebFilter,
                    testTag = "setup_grant_web_filter_button"
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SetupPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onGrant: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.onboarding_perm_active),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.onboarding_perm_active),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            OutlinedButton(
                onClick = onGrant,
                shape = CircleShape,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_perm_grant),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
