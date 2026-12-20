package com.iosuite.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

object ContactPrefs {
    const val CALL = "call"
    const val MESSAGE = "message"
    const val VIDEO = "video"
    const val MAIL = "mail"

    const val KIND_FAVORITE = "fav"
    const val KIND_SIM = "sim"

    class Favorite(val action: String, val value: String)

    var version by mutableIntStateOf(0)
        private set

    private fun fav(ctx: Context) = ctx.applicationContext.getSharedPreferences("suite_favorites", Context.MODE_PRIVATE)
    private fun sim(ctx: Context) = ctx.applicationContext.getSharedPreferences("suite_contact_sim", Context.MODE_PRIVATE)

    fun favorite(ctx: Context, id: Long): Favorite? {
        val raw = fav(ctx).getString(id.toString(), null) ?: return null
        val i = raw.indexOf('|')
        if (i <= 0) return null
        return Favorite(raw.substring(0, i), raw.substring(i + 1))
    }

    fun setFavorite(ctx: Context, id: Long, action: String, value: String, share: Boolean = true) {
        fav(ctx).edit().putString(id.toString(), "$action|$value").apply()
        version++
        if (share) SuiteBridge.notifyPref(ctx, id, KIND_FAVORITE, action, value)
    }

    fun removeFavorite(ctx: Context, id: Long, share: Boolean = true) {
        fav(ctx).edit().remove(id.toString()).apply()
        version++
        if (share) SuiteBridge.notifyPref(ctx, id, KIND_FAVORITE, "", "")
    }

    fun simOf(ctx: Context, id: Long): String? = sim(ctx).getString(id.toString(), null)?.takeIf { it.isNotEmpty() }

    fun setSim(ctx: Context, id: Long, simId: String?, share: Boolean = true) {
        sim(ctx).edit().apply { if (simId.isNullOrEmpty()) remove(id.toString()) else putString(id.toString(), simId) }.apply()
        version++
        if (share) SuiteBridge.notifyPref(ctx, id, KIND_SIM, "", simId.orEmpty())
    }

    fun apply(ctx: Context, id: Long, kind: String, action: String, value: String) {
        if (id < 0) return
        when (kind) {
            KIND_FAVORITE -> if (action.isEmpty()) removeFavorite(ctx, id, false) else setFavorite(ctx, id, action, value, false)
            KIND_SIM -> setSim(ctx, id, value, false)
        }
    }
}
