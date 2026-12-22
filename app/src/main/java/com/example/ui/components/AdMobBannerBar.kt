package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ads.AdIds
import com.example.ads.AdsConsent
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView

object AdMobBannerConfig {
    /**
     * Offline UI-test seam so Robolectric Compose layout tests can render the exact adaptive banner
     * height and verify non-overlap without requiring Google Play Services APK.
     */
    @Volatile
    var bypassNativeAdViewForTest: Boolean = false
}

/**
 * Policy-compliant anchored adaptive AdMob banner placed outside every drawing/creation workspace.
 * Uses Google Mobile Ads SDK 25.6.0 [AdSize.getLargeAnchoredAdaptiveBannerAdSize], manages [AdView]
 * lifecycle (`pause`, `resume`, `destroy`), and only loads ads after [AdsConsent.isMobileAdsReady].
 */
@Composable
fun AdMobBannerBar(
    adUnitId: String = AdIds.BANNER,
    modifier: Modifier = Modifier,
    bypassNativeAdViewForTest: Boolean = AdMobBannerConfig.bypassNativeAdViewForTest
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInspectionMode = LocalInspectionMode.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.coerceAtLeast(320)

    val adaptiveAdSize = remember(context, screenWidthDp) {
        runCatching {
            AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, screenWidthDp)
        }.getOrNull() ?: AdSize.BANNER
    }
    val bannerHeightDp = remember(adaptiveAdSize) {
        adaptiveAdSize.height.takeIf { it > 0 } ?: 50
    }

    var isMobileAdsReady by remember { mutableStateOf(AdsConsent.isMobileAdsReady) }
    LaunchedEffect(Unit) {
        if (!isMobileAdsReady) {
            AdsConsent.whenReady {
                isMobileAdsReady = true
            }
        }
    }

    val useTestPreview = isInspectionMode || bypassNativeAdViewForTest
    if (!useTestPreview && !isMobileAdsReady) {
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0B0D14))
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = Color(0xFF282D3E)
        )
        if (useTestPreview) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeightDp.dp)
                    .padding(horizontal = 8.dp)
                    .testTag("admob_banner_view"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Ad • $adUnitId",
                    color = Color(0xFF7D859B),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            val adView = remember(context, adUnitId, adaptiveAdSize) {
                AdView(context).apply {
                    setAdUnitId(adUnitId)
                    setAdSize(adaptiveAdSize)
                    loadAd(AdRequest.Builder().build())
                }
            }

            DisposableEffect(lifecycleOwner, adView) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> runCatching { adView.resume() }
                        Lifecycle.Event.ON_PAUSE -> runCatching { adView.pause() }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    runCatching { adView.destroy() }
                }
            }

            AndroidView(
                factory = { adView },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeightDp.dp)
                    .testTag("admob_banner_view")
            )
        }
    }
}
