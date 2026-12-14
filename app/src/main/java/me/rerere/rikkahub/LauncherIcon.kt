package me.rerere.rikkahub

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

internal enum class LauncherIcon(
    private val alias: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
) {
    Light("LauncherLight", R.mipmap.ic_launcher_light, R.string.launcher_icon_light),
    Dark("LauncherDark", R.mipmap.ic_launcher_dark, R.string.launcher_icon_dark),
    Original("LauncherOriginal", R.mipmap.ic_launcher, R.string.launcher_icon_original);

    private fun component(context: Context) = ComponentName(context, "${context.packageName}.$alias")

    fun select(context: Context) {
        val manager = context.packageManager
        val flags = PackageManager.DONT_KILL_APP
        // Older Android versions must enable the new entry before disabling the old one.
        val changes = entries.sortedByDescending { it == this }.map { option ->
            val state = if (option == this) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            option.component(context) to state
        }
        if (Build.VERSION.SDK_INT >= 33) {
            manager.setComponentEnabledSettings(changes.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(component, state, flags)
            })
        } else {
            changes.forEach { (component, state) ->
                manager.setComponentEnabledSetting(component, state, flags)
            }
        }
    }

    companion object {
        // PackageManager persists the selection; Light is the manifest default.
        fun current(context: Context): LauncherIcon = entries.firstOrNull {
            context.packageManager.getComponentEnabledSetting(it.component(context)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: Light
    }
}
