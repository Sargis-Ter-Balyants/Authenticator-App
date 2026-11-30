package com.example.authvault.commerce

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@Composable
fun PremiumScreen(controller: CommerceController, activity: Activity, onBack: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onBack) { Text(stringResource(R.string.premium_back)) }
        Text(stringResource(R.string.premium_title), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.premium_detail))
        if (state.entitlement == Entitlement.PREMIUM) {
            Text(stringResource(R.string.premium_owned), color = MaterialTheme.colorScheme.primary)
        } else {
            state.price?.let { price ->
                Button({ controller.purchase(activity) }, enabled = state.status !in listOf(PurchaseStatus.PENDING, PurchaseStatus.VERIFYING)) {
                    Text(stringResource(R.string.premium_buy, price))
                }
            }
        }
        val message = when (state.status) {
            PurchaseStatus.PENDING -> R.string.premium_pending
            PurchaseStatus.VERIFYING -> R.string.premium_verifying
            PurchaseStatus.CANCELED -> R.string.premium_cancel
            PurchaseStatus.UNAVAILABLE -> R.string.premium_error
            PurchaseStatus.READY -> null
        }
        message?.let { Text(stringResource(it)) }
        OutlinedButton(controller::refresh) { Text(stringResource(R.string.premium_restore)) }
        listOf(BuildConfig.PRIVACY_URL to R.string.premium_privacy, BuildConfig.TERMS_URL to R.string.premium_terms).forEach { (url, label) ->
            if (url.startsWith("https://")) {
                TextButton({
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    runCatching { activity.startActivity(intent) }
                }) { Text(stringResource(label)) }
            }
        }
    }
}

private fun connected(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

@Composable
fun SettingsAdvertising(controller: CommerceController, activity: Activity) {
    val state by controller.state.collectAsStateWithLifecycle()
    if (state.entitlement != Entitlement.FREE) return
    val consent = remember(activity) { UserMessagingPlatform.getConsentInformation(activity) }
    var eligible by remember(activity) { mutableStateOf(false) }
    var showChoices by remember(activity) { mutableStateOf(false) }
    var revision by remember(activity) { mutableIntStateOf(0) }
    LaunchedEffect(activity, revision) {
        eligible = false
        if (!connected(activity)) return@LaunchedEffect
        val refreshed = suspendCancellableCoroutine { continuation ->
            consent.requestConsentInfoUpdate(
                activity,
                ConsentRequestParameters.Builder().build(),
                { if (continuation.isActive) continuation.resume(true) },
                { if (continuation.isActive) continuation.resume(false) }
            )
        }
        showChoices = consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (!refreshed || controller.state.value.entitlement != Entitlement.FREE) return@LaunchedEffect
        val completed = suspendCancellableCoroutine { continuation ->
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                if (continuation.isActive) continuation.resume(it == null)
            }
        }
        showChoices = consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (completed && eligibleForBanner(controller.state.value.entitlement, consent.canRequestAds(), connected(activity))) {
            suspendCancellableCoroutine { continuation ->
                MobileAds.initialize(activity.applicationContext) { if (continuation.isActive) continuation.resume(Unit) }
            }
            eligible = eligibleForBanner(controller.state.value.entitlement, consent.canRequestAds(), connected(activity))
        }
    }
    if (showChoices) {
        TextButton({
            eligible = false
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { revision++ }
        }) { Text(stringResource(R.string.ad_choices)) }
    }
    if (eligible) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth.value.toInt().coerceAtLeast(1)
            key(width) {
                AndroidView(factory = { context ->
                    AdView(context).apply {
                        adUnitId = BuildConfig.BANNER_ID
                        setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, width))
                        if (eligibleForBanner(controller.state.value.entitlement, consent.canRequestAds(), connected(context))) {
                            loadAd(AdRequest.Builder().build())
                        }
                    }
                }, onRelease = { it.destroy() }, update = {})
            }
        }
    }
}
