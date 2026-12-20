package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface RewardedAdState {
    data object Idle : RewardedAdState
    data object Loading : RewardedAdState
    data object Ready : RewardedAdState
    data object Showing : RewardedAdState
    data class Error(val message: String) : RewardedAdState
}

/**
 * Manages AdMob initialization, preloading, and showing rewarded video ads
 * that grant +2 minutes (120 seconds) of social-app reward time per completed view.
 */
class RewardedAdManager(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _adState = MutableStateFlow<RewardedAdState>(RewardedAdState.Idle)
    val adState: StateFlow<RewardedAdState> = _adState.asStateFlow()

    @Volatile private var isInitialized = false
    @Volatile private var isInitializing = false
    private var rewardedAd: RewardedAd? = null

    fun initializeAsync() {
        if (isInitialized || isInitializing) return
        isInitializing = true
        scope.launch {
            val initialized = runCatching {
                MobileAds.initialize(appContext) {
                    isInitialized = true
                    isInitializing = false
                    mainHandler.post { loadAd() }
                }
                true
            }.getOrElse { err ->
                Log.w(TAG, "MobileAds initialization skipped or failed", err)
                isInitializing = false
                false
            }
            if (!initialized) {
                _adState.value = RewardedAdState.Idle
            }
        }
    }

    fun loadAd() {
        mainHandler.post {
            if (!isInitialized) {
                initializeAsync()
                return@post
            }
            if (rewardedAd != null) {
                _adState.value = RewardedAdState.Ready
                return@post
            }
            if (_adState.value is RewardedAdState.Loading || _adState.value is RewardedAdState.Showing) {
                return@post
            }
            _adState.value = RewardedAdState.Loading
            runCatching {
                val request = AdRequest.Builder().build()
                RewardedAd.load(
                    appContext,
                    AD_UNIT_ID,
                    request,
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            rewardedAd = ad
                            _adState.value = RewardedAdState.Ready
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            Log.w(TAG, "Rewarded ad failed to load: ${loadAdError.message}")
                            rewardedAd = null
                            _adState.value = RewardedAdState.Error(loadAdError.message)
                        }
                    }
                )
            }.onFailure { err ->
                Log.w(TAG, "RewardedAd.load threw", err)
                rewardedAd = null
                _adState.value = RewardedAdState.Error(err.message ?: "Load failed")
            }
        }
    }

    fun showAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onLoading: () -> Unit,
        onUnavailable: () -> Unit
    ) {
        mainHandler.post {
            val ad = rewardedAd
            if (ad == null) {
                if (_adState.value is RewardedAdState.Loading) {
                    onLoading()
                } else {
                    loadAd()
                    onUnavailable()
                }
                return@post
            }

            rewardedAd = null
            _adState.value = RewardedAdState.Showing
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    _adState.value = RewardedAdState.Idle
                    loadAd()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    Log.w(TAG, "Rewarded ad failed to show: ${adError.message}")
                    _adState.value = RewardedAdState.Error(adError.message)
                    onUnavailable()
                    loadAd()
                }
            }

            val shown = runCatching {
                ad.show(activity) {
                    onRewardEarned()
                }
                true
            }.getOrElse { err ->
                Log.w(TAG, "ad.show failed", err)
                false
            }
            if (!shown) {
                _adState.value = RewardedAdState.Idle
                onUnavailable()
                loadAd()
            }
        }
    }

    companion object {
        private const val TAG = "RewardedAdManager"
        const val AD_UNIT_ID = "ca-app-pub-3135448824794359/4103053927"
        const val REWARD_DURATION_SECONDS = 120
    }
}
