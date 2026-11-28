// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui

import android.content.Context
import androidx.core.content.edit
import app.nectarlink.android.ui.theme.Appearance
import app.nectarlink.android.ui.theme.Tokens
import app.nectarlink.android.ui.theme.normalizeHomeCardHex
import app.nectarlink.android.ui.walkthrough.WalkthroughPersistence
import app.nectarlink.android.ui.walkthrough.WalkthroughStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The app's look and the settings of the parts this build keeps, saved in shared preferences. */
@androidx.compose.runtime.Stable
class Preferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    private val _appearance = MutableStateFlow(load())
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    private val _touchpadSensitivity = MutableStateFlow(prefs.getFloat(TOUCHPAD_SENSITIVITY, 1.0f).coerceIn(0.4f, 3.0f))
    val touchpadSensitivity: StateFlow<Float> = _touchpadSensitivity.asStateFlow()

    private val _volumeKeysControlPc = MutableStateFlow(prefs.getBoolean(VOLUME_KEYS_CONTROL_PC, true))
    val volumeKeysControlPc: StateFlow<Boolean> = _volumeKeysControlPc.asStateFlow()

    private val _hideFromRecents = MutableStateFlow(prefs.getBoolean(HIDE_FROM_RECENTS, false))
    val hideFromRecents: StateFlow<Boolean> = _hideFromRecents.asStateFlow()

    private val _backgroundServiceEnabled = MutableStateFlow(prefs.getBoolean(BACKGROUND_SERVICE_ENABLED, true))
    val backgroundServiceEnabled: StateFlow<Boolean> = _backgroundServiceEnabled.asStateFlow()

    private val preferenceChangeListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == BACKGROUND_SERVICE_ENABLED) {
                _backgroundServiceEnabled.value = prefs.getBoolean(BACKGROUND_SERVICE_ENABLED, true)
            }
        }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceChangeListener)
    }

    private val _walkthrough = MutableStateFlow(loadWalkthrough())
    val walkthrough: StateFlow<WalkthroughPersistence> = _walkthrough.asStateFlow()

    private fun load(): Appearance {
        val defaults = Appearance()
        return sanitizeAppearance(
            theme = prefs.getString(THEME, defaults.theme),
            mode = prefs.getString(MODE, defaults.mode),
            seed = prefs.getString(SEED, defaults.seed),
            dynamicColor = prefs.getBoolean(DYNAMIC, defaults.dynamicColor),
            amoled = prefs.getBoolean(AMOLED, defaults.amoled),
            combMotion = prefs.getBoolean(COMB_MOTION, defaults.combMotion),
            homeCardSeed = prefs.getString(HOME_CARD_SEED, defaults.homeCardSeed),
        )
    }

    private fun loadWalkthrough(): WalkthroughPersistence {
        val completed = prefs.getBoolean(WALKTHROUGH_COMPLETED, false)
        val rawStep = prefs.getInt(WALKTHROUGH_STEP, 0)
        return WalkthroughPersistence(
            completed = completed,
            currentStepIndex = rawStep.coerceIn(0, WalkthroughStep.entries.lastIndex),
        )
    }

    fun update(change: (Appearance) -> Appearance) {
        val next = sanitizeAppearance(change(_appearance.value))
        prefs.edit {
            putString(THEME, next.theme)
            putString(MODE, next.mode)
            putString(SEED, next.seed)
            putBoolean(DYNAMIC, next.dynamicColor)
            putBoolean(AMOLED, next.amoled)
            putBoolean(COMB_MOTION, next.combMotion)
            putString(HOME_CARD_SEED, next.homeCardSeed)
        }
        _appearance.value = next
    }

    fun updateTouchpadSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.4f, 3.0f)
        prefs.edit { putFloat(TOUCHPAD_SENSITIVITY, clamped) }
        _touchpadSensitivity.value = clamped
    }

    fun updateVolumeKeysControlPc(enabled: Boolean) {
        prefs.edit { putBoolean(VOLUME_KEYS_CONTROL_PC, enabled) }
        _volumeKeysControlPc.value = enabled
        (appContext as app.nectarlink.android.NectarlinkApplication).core.pcMedia.volumeKeys(enabled)
    }

    fun updateHideFromRecents(hide: Boolean) {
        prefs.edit { putBoolean(HIDE_FROM_RECENTS, hide) }
        _hideFromRecents.value = hide
        applyHideFromRecents(appContext, hide)
    }

    fun updateBackgroundServiceEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(BACKGROUND_SERVICE_ENABLED, enabled) }
        _backgroundServiceEnabled.value = enabled
    }

    fun updateWalkthrough(change: (WalkthroughPersistence) -> WalkthroughPersistence) {
        val current = _walkthrough.value
        val next = change(current).let {
            it.copy(currentStepIndex = it.currentStepIndex.coerceIn(0, WalkthroughStep.entries.lastIndex))
        }
        if (next == current) return
        prefs.edit {
            putBoolean(WALKTHROUGH_COMPLETED, next.completed)
            putInt(WALKTHROUGH_STEP, next.currentStepIndex)
        }
        _walkthrough.value = next
    }

    companion object {
        private const val THEME = "theme"
        private const val MODE = "mode"
        private const val SEED = "seed"
        private const val DYNAMIC = "dynamic_color"
        private const val AMOLED = "amoled_black"
        private const val COMB_MOTION = "comb_motion"
        private const val HOME_CARD_SEED = "home_card_seed"
        private const val TOUCHPAD_SENSITIVITY = "touchpad_sensitivity"
        private const val VOLUME_KEYS_CONTROL_PC = "volume_keys_control_pc"
        private const val HIDE_FROM_RECENTS = "hide_from_recents"
        internal const val BACKGROUND_SERVICE_ENABLED = "background_service_enabled"
        private const val AWAY_MODE = "away_mode"
        private const val OWN_NAME = "own_name"
        private const val USB_ONLY = "usb_only"
        private const val BLUETOOTH_LINK = "bluetooth_link"
        private const val WALKTHROUGH_COMPLETED = "walkthrough_completed"
        private const val WALKTHROUGH_STEP = "walkthrough_step"

        /** The name the user gave this phone, or "" for Android's (#648). */
        fun ownName(context: Context): String =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getString(OWN_NAME, "").orEmpty()

        fun setOwnName(context: Context, name: String) {
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit { putString(OWN_NAME, name) }
        }

        val VALID_THEMES = setOf("hive", "bloom", "graphite", "glass")
        val VALID_MODES = setOf("system", "light", "dark")

        fun sanitizeAppearance(
            theme: String?,
            mode: String?,
            seed: String?,
            dynamicColor: Boolean = true,
            amoled: Boolean = false,
            combMotion: Boolean = true,
            homeCardSeed: String? = null,
        ): Appearance {
            val defaults = Appearance()
            val safeTheme = theme?.takeIf { it in VALID_THEMES } ?: defaults.theme
            val safeMode = mode?.takeIf { it in VALID_MODES } ?: defaults.mode
            val safeSeed = seed?.takeIf { it == "artwork" || it in Tokens.bloomSeeds } ?: defaults.seed
            return Appearance(
                theme = safeTheme,
                mode = safeMode,
                seed = safeSeed,
                dynamicColor = dynamicColor,
                amoled = amoled,
                combMotion = combMotion,
                homeCardSeed = homeCardSeed?.takeIf { it in Tokens.bloomSeeds } ?: normalizeHomeCardHex(homeCardSeed),
            )
        }

        fun sanitizeAppearance(appearance: Appearance): Appearance =
            sanitizeAppearance(
                theme = appearance.theme,
                mode = appearance.mode,
                seed = appearance.seed,
                dynamicColor = appearance.dynamicColor,
                amoled = appearance.amoled,
                combMotion = appearance.combMotion,
                homeCardSeed = appearance.homeCardSeed,
            )

        fun isVolumeKeysControlPcEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(VOLUME_KEYS_CONTROL_PC, true)

        /**
         * Keeps Nectar Control's tasks out of the recent apps screen, or puts them
         * back (#409): where clearing recent apps also stops what's running,
         * Nectar Control then can't be closed by accident.
         */
        fun applyHideFromRecents(context: Context, hide: Boolean) {
            runCatching {
                context.getSystemService(android.app.ActivityManager::class.java)?.appTasks?.forEach {
                    it.setExcludeFromRecents(hide)
                }
            }
        }

        /** Whether Nectar Control keeps out of the recent apps screen (#409). */
        fun isHideFromRecents(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(HIDE_FROM_RECENTS, false)

        fun isAwayModeEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(AWAY_MODE, false)

        /** Whether PCs may reach this phone over Bluetooth when nothing else does (#313). */
        fun isBluetoothLinkEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(BLUETOOTH_LINK, false)

        fun setBluetoothLinkEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit { putBoolean(BLUETOOTH_LINK, enabled) }
        }

        fun setAwayModeEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit { putBoolean(AWAY_MODE, enabled) }
        }

        fun isUsbOnlyEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(USB_ONLY, false)

        fun setUsbOnlyEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit { putBoolean(USB_ONLY, enabled) }
        }

        fun isBackgroundServiceEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean(BACKGROUND_SERVICE_ENABLED, true)

        fun setBackgroundServiceEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit { putBoolean(BACKGROUND_SERVICE_ENABLED, enabled) }
        }
    }
}
