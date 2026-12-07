/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.metrolist.android.R
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.app_icon_aurum_dark
import com.metrolist.shared.generated.resources.app_icon_aurum_light
import com.metrolist.shared.generated.resources.app_icon_gradient_dark
import com.metrolist.shared.generated.resources.app_icon_gradient_light
import com.metrolist.shared.generated.resources.app_icon_haze_dark
import com.metrolist.shared.generated.resources.app_icon_haze_light
import com.metrolist.shared.generated.resources.app_icon_leap_dark
import com.metrolist.shared.generated.resources.app_icon_leap_light
import com.metrolist.shared.generated.resources.app_icon_metromallow
import com.metrolist.shared.generated.resources.app_icon_original
import com.metrolist.shared.generated.resources.app_icon_pride_aurora
import com.metrolist.shared.generated.resources.app_icon_pride_spectrum
import com.metrolist.shared.generated.resources.app_icon_static
import com.metrolist.shared.generated.resources.app_icon_train_black
import com.metrolist.shared.generated.resources.app_icon_train_white
import com.metrolist.shared.generated.resources.app_icon_zenith_dark
import com.metrolist.shared.generated.resources.app_icon_zenith_light
import com.metrolist.shared.settings.Settings
import org.jetbrains.compose.resources.StringResource

private const val MANIFEST_PACKAGE = "com.metrolist.android"
private val LEGACY_ALIAS_NAMES = listOf("MainActivityDefault", "MainActivityDynamic", "MainActivityDynamicBg")

enum class AppIcon(
    val aliasName: String,
    val labelRes: StringResource,
    @DrawableRes val previewRes: Int,
    @DrawableRes val previewBackgroundRes: Int? = null,
    val enabledByDefault: Boolean = false,
) {
    ORIGINAL(
        aliasName = "MainActivityOriginal",
        labelRes = Res.string.app_icon_original,
        previewRes = R.drawable.musicplex_icon_01,
        enabledByDefault = true,
    ),
    AURUM_DARK(
        aliasName = "MainActivityAurumDark",
        labelRes = Res.string.app_icon_aurum_dark,
        previewRes = R.drawable.musicplex_icon_02,
    ),
    AURUM_LIGHT(
        aliasName = "MainActivityAurumLight",
        labelRes = Res.string.app_icon_aurum_light,
        previewRes = R.drawable.musicplex_icon_03,
    ),
    HAZE_DARK(
        aliasName = "MainActivityHazeDark",
        labelRes = Res.string.app_icon_haze_dark,
        previewRes = R.drawable.musicplex_icon_04,
    ),
    ARCTIC_HAZE(
        aliasName = "MainActivityArcticHaze",
        labelRes = Res.string.app_icon_haze_light,
        previewRes = R.drawable.musicplex_icon_05,
    ),
    LEAP_DARK(
        aliasName = "MainActivityLeapDark",
        labelRes = Res.string.app_icon_leap_dark,
        previewRes = R.drawable.musicplex_icon_06,
    ),
    LAVENDER_LEAP(
        aliasName = "MainActivityLavenderLeap",
        labelRes = Res.string.app_icon_leap_light,
        previewRes = R.drawable.musicplex_icon_07,
    ),
    METROMALLOW(
        aliasName = "MainActivityMetromallow",
        labelRes = Res.string.app_icon_metromallow,
        previewRes = R.drawable.musicplex_icon_08,
    ),
    PRIDE_SPECIAL(
        aliasName = "MainActivityPrideSpecial",
        labelRes = Res.string.app_icon_pride_aurora,
        previewRes = R.drawable.musicplex_icon_09,
    ),
    PRIDE_SPECTRUM(
        aliasName = "MainActivityPrideSpectrum",
        labelRes = Res.string.app_icon_pride_spectrum,
        previewRes = R.drawable.musicplex_icon_10,
    ),
    STATIC(
        aliasName = "MainActivityKayeStatic",
        labelRes = Res.string.app_icon_static,
        previewRes = R.drawable.musicplex_icon_11,
    ),
    ZENITH_WHITE(
        aliasName = "MainActivityZenithWhite",
        labelRes = Res.string.app_icon_zenith_dark,
        previewRes = R.drawable.musicplex_icon_12,
    ),
    ZENITH_BLACK(
        aliasName = "MainActivityZenithBlack",
        labelRes = Res.string.app_icon_zenith_light,
        previewRes = R.drawable.musicplex_icon_13,
    ),
    GRADIENT(
        aliasName = "MainActivityGradient",
        labelRes = Res.string.app_icon_gradient_dark,
        previewRes = R.drawable.musicplex_icon_14,
    ),
    GRADIENT_LIGHT(
        aliasName = "MainActivityGradientLight",
        labelRes = Res.string.app_icon_gradient_light,
        previewRes = R.drawable.musicplex_icon_15,
    ),
    TRAIN_BLACK(
        aliasName = "MainActivityTrainBlack",
        labelRes = Res.string.app_icon_train_black,
        previewRes = R.drawable.musicplex_icon_16,
    ),
    TRAIN_WHITE(
        aliasName = "MainActivityTrainWhite",
        labelRes = Res.string.app_icon_train_white,
        previewRes = R.drawable.musicplex_icon_17,
    ),
    ;

    companion object {
        fun fromPreference(value: String): AppIcon = entries.firstOrNull { it.name == value } ?: ORIGINAL
    }
}

object IconUtils {
    @Synchronized
    fun syncWithPreference(context: Context) = setIcon(context, AppIcon.fromPreference(Settings.shared.appIcon))

    @Synchronized
    fun setIcon(
        context: Context,
        icon: AppIcon,
    ) {
        val pm = context.packageManager
        val selectedComponent = icon.componentName(context)

        if (!pm.isEnabled(selectedComponent, icon.enabledByDefault)) {
            pm.setComponentEnabledSetting(
                selectedComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }

        AppIcon.entries.filterNot { it == icon }.forEach { other ->
            val component = other.componentName(context)
            if (pm.isEnabled(component, other.enabledByDefault)) {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }

        LEGACY_ALIAS_NAMES.forEach { aliasName ->
            val component = ComponentName(context, "$MANIFEST_PACKAGE.$aliasName")
            if (pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    private fun AppIcon.componentName(context: Context) = ComponentName(context, "$MANIFEST_PACKAGE.$aliasName")

    private fun PackageManager.isEnabled(
        component: ComponentName,
        enabledByDefault: Boolean,
    ): Boolean =
        when (getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> enabledByDefault
            else -> false
        }
}
