package me.rerere.rikkahub.ui.navigation

import android.os.Bundle
import android.util.SparseArray
import java.util.Collections
import java.util.IdentityHashMap
import me.rerere.rikkahub.Screen

/** NavKeySerializer looks up concrete JVM names. Remap only the two retired, fieldless routes. */
internal fun migrateRetiredNavigationState(state: Bundle?) {
    if (state == null) return
    val retired = setOf(
        "me.rerere.rikkahub.Screen\$SettingPreferencesAdvancedAppearance",
        "me.rerere.rikkahub.Screen\$SettingPreferencesMessageStyle",
    )
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    @Suppress("DEPRECATION")
    fun visit(value: Any?, depth: Int) {
        if (value == null || depth > 64 || !visited.add(value)) return
        when (value) {
            is Bundle -> {
                // Never rewrite arbitrary user text or a similarly named field in another object.
                if ((value.get("type") as? String) in retired && value.get("value") is Bundle) {
                    value.putString("type", Screen.SettingPreferences::class.java.name)
                }
                value.keySet().toList().forEach { visit(value.get(it), depth + 1) }
            }
            is List<*> -> value.forEach { visit(it, depth + 1) }
            is Array<*> -> value.forEach { visit(it, depth + 1) }
            is SparseArray<*> -> for (index in 0 until value.size()) visit(value.valueAt(index), depth + 1)
        }
    }
    visit(state, 0)
}
