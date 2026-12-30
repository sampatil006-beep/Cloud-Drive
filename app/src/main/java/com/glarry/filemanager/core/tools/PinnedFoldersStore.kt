package com.glarry.filemanager.core.tools

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.glarry.filemanager.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PinnedFolder(val label: String, val path: String, val isDrive: Boolean = false, val accountEmail: String? = null)

object PinnedFoldersStore {
    private const val PREFS = "pinned_folders_prefs"
    private const val KEY = "pins_json"

    private val _pins = MutableStateFlow<List<PinnedFolder>>(emptyList())
    val pins: StateFlow<List<PinnedFolder>> = _pins.asStateFlow()

    fun init(context: Context) {
        _pins.value = load(context)
    }

    fun add(context: Context, pin: PinnedFolder) {
        val list = load(context).filterNot { it.path == pin.path && it.accountEmail == pin.accountEmail } + pin
        save(context, list)
    }

    fun remove(context: Context, path: String) {
        save(context, load(context).filterNot { it.path == path })
    }

    fun pinToHomeScreen(context: Context, label: String, path: String): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra("open_folder_path", path)
        }
        val shortcut = ShortcutInfo.Builder(context, "folder_${path.hashCode()}")
            .setShortLabel(label.take(24).ifBlank { "Folder" })
            .setLongLabel(label)
            .setIcon(Icon.createWithResource(context, android.R.drawable.ic_menu_agenda))
            .setIntent(intent)
            .build()
        return runCatching { sm.requestPinShortcut(shortcut, null) }.getOrDefault(false)
    }

    private fun load(context: Context): List<PinnedFolder> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        PinnedFolder(
                            label = o.getString("label"),
                            path = o.getString("path"),
                            isDrive = o.optBoolean("isDrive", false),
                            accountEmail = o.optString("accountEmail", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, list: List<PinnedFolder>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("label", it.label)
                put("path", it.path)
                put("isDrive", it.isDrive)
                put("accountEmail", it.accountEmail ?: "")
            })
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
        _pins.value = list
    }
}
