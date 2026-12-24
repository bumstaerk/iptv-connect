package com.iptvconnect.tv.ui

import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason

fun SourceException.userMessage(): String = when (reason) {
    Reason.InvalidAddress ->
        "That server address doesn't look right. It should look like http://example.com:8080"
    Reason.LoginRejected -> "The server did not accept this username and password."
    Reason.AccountInactive -> "This account has expired or been disabled by the provider."
    Reason.HostNotFound ->
        "Can't find that server. Check the address and the TV's internet connection."
    Reason.Timeout -> "The server took too long to answer."
    Reason.Unreachable -> "Can't reach the server. Check the address, the port and the connection."
    Reason.InsecureConnection ->
        "Can't make a secure connection. If the provider uses http, type http:// in the address."
    Reason.ServerError -> "The server reported a problem (HTTP $httpStatus)."
    Reason.UnexpectedResponse ->
        "The server's answer wasn't understood. Check that the address is for an Xtream login."
}
