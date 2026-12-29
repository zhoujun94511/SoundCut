package com.soundcut.app.ui

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.soundcut.app.BuildConfig
import com.soundcut.app.R
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.ui.icons.AppIcons
import com.soundcut.app.ui.theme.ExtractorTheme
import kotlinx.coroutines.delay

private val SurfaceEnterEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

/**
 * 1:1 Stitch `splash.html` Animated Lottie Splash Screen:
 * - Renders `res/raw/lottie_splash_soundcut.json` (`144dp × 144dp`): expanding Electric Cyan
 *   rounded-square acoustic ring, Cobalt-Blue gradient rounded badge pop, frosted prism rise,
 *   and 5 staggered White-to-Cyan soundwave bars popping & pulsing from `center bottom`.
 * - Baseline-aligned `声萃` (`28sp` Bold) + Cobalt-Blue `SoundCut` (`15sp` SemiBold) title lockup
 *   and tagline (`380ms` delayed `460ms` entrance), plus monospace bottom footer.
 * - Respects OS `ANIMATOR_DURATION_SCALE == 0f` reduced-motion setting.
 */
@Composable
internal fun BrandLottieSplashScreen(
    readyToAnimate: Boolean,
    holdDurationMs: Long,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reducedMotion = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val splashComposition by rememberLottieComposition(
        LottieCompositionSpec.RawRes(R.raw.lottie_splash_soundcut),
    )

    // Only start playing Lottie & counting visible hold time AFTER system splash exits AND Lottie JSON is decoded
    val canStartMotion = readyToAnimate && (reducedMotion || splashComposition != null)
    val lottieProgress by animateLottieCompositionAsState(
        composition = splashComposition,
        isPlaying = canStartMotion && !reducedMotion,
        iterations = 1,
        ignoreSystemAnimatorScale = !reducedMotion,
    )

    var textVisible by remember { mutableStateOf(false) }
    LaunchedEffect(canStartMotion, reducedMotion) {
        if (canStartMotion) {
            if (reducedMotion) {
                textVisible = true
                delay(1800L)
                onFinished()
            } else {
                delay(280L)
                textVisible = true
                delay((holdDurationMs - 280L).coerceAtLeast(1800L))
                onFinished()
            }
        }
    }
    val textAlpha by animateFloatAsState(
        targetValue = if (textVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 460, easing = SurfaceEnterEasing),
        label = "splashTextAlpha",
    )
    val slidePx = remember(density) { with(density) { 8.dp.toPx() } }
    val textOffsetY by animateFloatAsState(
        targetValue = if (textVisible) 0f else slidePx,
        animationSpec = tween(durationMillis = 460, easing = SurfaceEnterEasing),
        label = "splashTextOffset",
    )

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("splash_root")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSkip,
            ),
    ) {
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(stableSystemBarsWindowInsets()),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 448.dp)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Spacer matching splash.html <div class="h-8"></div>
                Spacer(modifier = Modifier.height(32.dp))

                // Center Brand & Lottie Animated Mark (splash.html <main>)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(144.dp),
                    ) {
                        if (!reducedMotion && splashComposition != null && canStartMotion) {
                            LottieAnimation(
                                composition = splashComposition,
                                progress = { lottieProgress },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("splash_lottie"),
                            )
                        } else {
                            // Zero-blink static vector mark while system SplashScreen hands off / composition parses
                            Image(
                                painter = painterResource(id = R.drawable.ic_soundcut_mark),
                                contentDescription = AppI18n.s(R.string.app_name),
                                modifier = Modifier.size(96.dp),
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.graphicsLayer {
                            alpha = textAlpha
                            translationY = textOffsetY
                        },
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = AppI18n.s(R.string.app_name),
                                fontSize = 28.sp,
                                lineHeight = 34.sp,
                                letterSpacing = (-0.4).sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Text(
                                text = AppI18n.s(R.string.splash_brand_sub),
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                        Text(
                            text = AppI18n.s(R.string.splash_tagline),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Bottom Version Footer (splash.html <footer>)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                ) {
                    Text(
                        text = AppI18n.s(R.string.splash_footer_format, BuildConfig.VERSION_NAME),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.graphicsLayer { alpha = textAlpha },
                    )
                }
            }
        }
    }
}

/**
 * 1:1 Stitch `welcome.html` First-Launch Welcome Screen:
 * - Top bar: borderless tonal language pill (`surfaceContainer`) on left + `跳过` / `Skip` on right.
 * - Left-aligned Brand Identity Header: `56dp` SoundCut vector mark + `28sp` headline + subtitle.
 * - 3 separate `16dp`-radius outlined cards (`surfaceContainerLowest` + `1dp` `outlineVariant`)
 *   with `40dp` (`12dp`-radius) semantic icon containers (`VerifiedUser`, `AudioFile`, `ContentCut`).
 * - Bottom CTA footer: full-width pill (`CircleShape`) `开始使用 →` button + supported containers note.
 */
@Composable
internal fun BrandWelcomeScreen(
    onToggleLanguage: () -> Unit,
    onFinishOnboarding: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableSystemBarsWindowInsets(),
        modifier = Modifier.testTag("welcome_root"),
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 448.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Action Row (welcome.html <header>)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = onToggleLanguage,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.testTag("welcome_language_toggle"),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.welcome_language_toggle),
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.3.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }

                    Surface(
                        onClick = onFinishOnboarding,
                        shape = CircleShape,
                        color = Color.Transparent,
                        modifier = Modifier.testTag("welcome_skip_button"),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.welcome_skip),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.2.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                // Main Welcome Content (welcome.html <main>)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Left-Aligned Brand Identity Header
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_soundcut_mark),
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                        )

                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = AppI18n.s(R.string.welcome_title),
                                fontSize = 28.sp,
                                lineHeight = 34.sp,
                                letterSpacing = (-0.4).sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = AppI18n.s(R.string.welcome_subtitle),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // 3 Separate Outlined Feature Cards
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WelcomeFeatureCard(
                            icon = AppIcons.VerifiedUser,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            iconBg = MaterialTheme.colorScheme.primaryContainer,
                            title = AppI18n.s(R.string.welcome_card_offline_title),
                            description = AppI18n.s(R.string.welcome_card_offline_desc),
                        )
                        WelcomeFeatureCard(
                            icon = AppIcons.AudioFile,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            iconBg = MaterialTheme.colorScheme.secondaryContainer,
                            title = AppI18n.s(R.string.welcome_card_formats_title),
                            description = AppI18n.s(R.string.welcome_card_formats_desc),
                        )
                        WelcomeFeatureCard(
                            icon = AppIcons.ContentCut,
                            iconTint = semantic.onSuccessContainer,
                            iconBg = semantic.successContainer,
                            title = AppI18n.s(R.string.welcome_card_pro_title),
                            description = AppI18n.s(R.string.welcome_card_pro_desc),
                        )
                    }
                }

                // Bottom CTA Footer (welcome.html <footer>)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = onFinishOnboarding,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("welcome_start_button"),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.welcome_get_started),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            letterSpacing = 0.1.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Text(
                        text = AppI18n.s(R.string.welcome_supported_containers),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        letterSpacing = 0.1.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeFeatureCard(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    description: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    letterSpacing = 0.1.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
