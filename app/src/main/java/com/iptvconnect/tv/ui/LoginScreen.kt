package com.iptvconnect.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.xtream.XtreamLogin

@Composable
fun LoginScreen(
    initial: XtreamLogin?,
    connecting: Boolean,
    error: String?,
    onConnect: (XtreamLogin) -> Unit,
) {
    // The password is kept out of saved state, which Android may write to disk.
    var server by rememberSaveable { mutableStateOf(initial?.server.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var showPassword by remember { mutableStateOf(false) }
    val complete = server.isNotBlank() && username.isNotBlank() && password.isNotEmpty()
    val first = remember { FocusRequester() }
    val connectButton = remember { FocusRequester() }
    val connect = {
        if (complete && !connecting) {
            onConnect(XtreamLogin(server.trim(), username.trim(), password))
        }
    }

    LaunchedEffect(Unit) { first.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 56.dp, vertical = 28.dp)
            .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Xtream login", style = MaterialTheme.typography.headlineMedium)
        Field(
            label = "Server address",
            hint = "Example: http://example.com:8080",
            value = server,
            onChange = { server = it },
            keyboard = KeyboardType.Uri,
            modifier = Modifier.focusRequester(first),
        )
        Field("Username", username, { username = it }, KeyboardType.Ascii)
        Field(
            label = "Password",
            value = password,
            onChange = { password = it },
            keyboard = KeyboardType.Password,
            // Otherwise the nearer "Show password" button would come first.
            modifier = Modifier.focusProperties { down = connectButton },
            hidden = !showPassword,
            onDone = connect,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Stays enabled while connecting: disabling the focused button would lose focus.
            Button(onClick = connect, Modifier.focusRequester(connectButton)) {
                Text(if (connecting) "Connecting…" else "Connect")
            }
            OutlinedButton(onClick = { showPassword = !showPassword }) {
                Text(if (showPassword) "Hide password" else "Show password")
            }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        else if (!complete) Text("Fill in all three fields, then choose Connect.")
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType,
    modifier: Modifier = Modifier,
    hint: String? = null,
    hidden: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val softKeyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)

    // With the keyboard open there is little room; scroll to the label as well as the field.
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) { if (focused) whole.bringIntoView() }

    Column(
        Modifier.bringIntoViewRequester(whole),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Always shown above the field, so it stays when the field is focused or filled.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(label, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
            if (hint != null) {
                Text(hint, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyLarge)
            }
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            cursorBrush = SolidColor(Color.White),
            visualTransformation =
                if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = keyboard,
                imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onNext = { focus.moveFocus(FocusDirection.Down) },
                onDone = {
                    defaultKeyboardAction(ImeAction.Done)
                    focus.moveFocus(FocusDirection.Down)
                    onDone?.invoke()
                },
            ),
            modifier = modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                // Compose does this itself only for remotes it recognises as a physical D-pad,
                // which leaves phone and HDMI-CEC remotes stuck in the field.
                .onPreviewKeyEvent {
                    val action: () -> Unit = when (it.key) {
                        Key.DirectionUp -> ({ focus.moveFocus(FocusDirection.Up) })
                        Key.DirectionDown -> ({ focus.moveFocus(FocusDirection.Down) })
                        Key.DirectionCenter -> ({ softKeyboard?.show() })
                        else -> return@onPreviewKeyEvent false
                    }
                    if (it.type == KeyEventType.KeyDown) action()
                    true
                }
                .semantics { contentDescription = label },
            decorationBox = { field ->
                Column(
                    Modifier
                        .background(Color(0xFF1E252C), shape)
                        .border(2.dp, if (focused) Color.White else Color(0xFF46525E), shape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) { field() }
            },
        )
    }
}
