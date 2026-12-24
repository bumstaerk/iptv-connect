package com.iptvconnect.tv.data

import android.content.Context
import androidx.core.content.edit
import com.iptvconnect.tv.xtream.XtreamLogin

interface LoginStore {
    fun load(): XtreamLogin?
    fun save(login: XtreamLogin)
    fun clear()
}

/** Kept in the app's private storage, which the manifest excludes from backup and transfer. */
class PrivateLoginStore(context: Context) : LoginStore {
    private val preferences = context.getSharedPreferences("login", Context.MODE_PRIVATE)

    override fun load(): XtreamLogin? {
        val server = preferences.getString("server", null) ?: return null
        val username = preferences.getString("username", null) ?: return null
        val password = preferences.getString("password", null) ?: return null
        return XtreamLogin(server, username, password)
    }

    override fun save(login: XtreamLogin) = preferences.edit {
        putString("server", login.server)
        putString("username", login.username)
        putString("password", login.password)
    }

    override fun clear() = preferences.edit { clear() }
}
