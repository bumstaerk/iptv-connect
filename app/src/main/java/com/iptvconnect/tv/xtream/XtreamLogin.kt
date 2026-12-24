package com.iptvconnect.tv.xtream

/** [toString] is overridden so the login cannot end up in a log by accident. */
data class XtreamLogin(val server: String, val username: String, val password: String) {
    override fun toString() = "XtreamLogin(***)"
}
