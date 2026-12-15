package com.hujiayucc.fretlogic.ui.theme

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import com.hujiayucc.fretlogic.R

internal class LauncherIcon(
    val alias: String,
    @param:DrawableRes val foreground: Int,
    @param:ColorRes val background: Int
)

internal val AppThemeStyle.launcherIcon: LauncherIcon
    get() = when (this) {
        AppThemeStyle.LIQUID_GLASS -> LauncherIcon(
            "LiquidGlass", R.mipmap.ic_launcher_foreground, R.color.launcher_glass_background
        )
        AppThemeStyle.CLASSIC_STUDIO -> LauncherIcon(
            "Classic", R.drawable.ic_launcher_classic_foreground, R.color.launcher_classic_background
        )
        AppThemeStyle.CYBER_NEON -> LauncherIcon(
            "CyberNeon", R.drawable.ic_launcher_neon_foreground, R.color.launcher_neon_background
        )
        AppThemeStyle.INDUSTRIAL_MONO -> LauncherIcon(
            "IndustrialMono", R.drawable.ic_launcher_industrial_foreground, R.color.launcher_industrial_background
        )
        AppThemeStyle.DYNAMIC_MONET -> LauncherIcon(
            "DynamicMonet", R.drawable.ic_launcher_monet_foreground, R.color.launcher_monet_background
        )
    }
