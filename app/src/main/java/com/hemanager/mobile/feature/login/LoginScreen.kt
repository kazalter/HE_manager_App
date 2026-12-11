package com.hemanager.mobile.feature.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.ApiClient
import com.hemanager.mobile.ui.theme.HeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 登录界面（HE OP 终端美学版）。
 *
 * 状态完全本地，登录成功通过 [onLoggedIn] 回调把 (serverUrl, token) 交还给调用者，
 * 持久化由调用者负责。
 *
 * 「创建第一个管理员」走 `/auth/bootstrap`，普通登录走 `/auth/login`。
 */
@Composable
fun LoginScreen(
    initialServer: String,
    serverHistory: List<String>,
    onRemoveServer: (String) -> Unit,
    onLoggedIn: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var server by rememberSaveable { mutableStateOf(initialServer) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    fun submit(bootstrap: Boolean) {
        if (busy) return
        val targetServer = normalizeServerUrl(server)
        if (targetServer.isBlank()) {
            message = "请填写服务器地址"
            return
        }
        if (username.isBlank() || password.isBlank()) {
            message = "请填写用户名和密码"
            return
        }
        focusManager.clearFocus()
        busy = true
        message = "正在连接…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val body = JSONObject()
                        .put("username", username.trim())
                        .put("password", password)
                    if (bootstrap) body.put("is_admin", true)
                    ApiClient(targetServer, "")
                        .postJson(if (bootstrap) "/auth/bootstrap" else "/auth/login", body, false)
                        .getString("access_token")
                }
            }
            busy = false
            result.onSuccess { onLoggedIn(targetServer, it) }
            result.onFailure { message = it.message ?: "登录失败" }
        }
    }

    var showHistory by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().background(HeColors.Ink).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 760.dp
        Row(Modifier.widthIn(max = 940.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(if (wide) 32.dp else 24.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 48.dp else 0.dp)) {
            if (wide) Column(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Outlined.VideoLibrary, null, tint = HeColors.Yellow, modifier = Modifier.size(48.dp))
                Text("HE Manager", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!wide) Text("HE Manager", color = HeColors.Yellow, style = MaterialTheme.typography.titleMedium)
                Text("连接媒体库", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("服务器地址") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    trailingIcon = if (serverHistory.isEmpty()) null else {
                        { IconButton(onClick = { showHistory = true }) { Icon(Icons.Default.History, "历史服务器") } }
                    })
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("账号") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit(false) }))
                if (message.isNotBlank()) Text(message, color = if (busy) HeColors.OpWhiteSoft else HeColors.OpDanger)
                Button(onClick = { submit(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Text(if (busy) "连接中…" else "登录")
                }
                TextButton(onClick = { submit(true) }, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("创建首个管理员账号")
                }
            }
        }
    }
    if (showHistory) AlertDialog(
        onDismissRequest = { showHistory = false }, title = { Text("历史服务器") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                serverHistory.forEach { address ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { server = address; showHistory = false }, modifier = Modifier.weight(1f)) {
                            Text(address)
                        }
                        IconButton(onClick = { onRemoveServer(address) }) { Icon(Icons.Default.Delete, "移除 $address") }
                    }
                }
                if (serverHistory.isEmpty()) Text("暂无历史服务器")
            }
        },
        confirmButton = { TextButton(onClick = { showHistory = false }) { Text("关闭") } },
    )
}

private fun normalizeServerUrl(value: String): String {
    val text = ApiClient.trimSlash(value)
    if (text.isBlank() || text.equals("http://", ignoreCase = true) || text.equals("https://", ignoreCase = true)) {
        return ""
    }
    return if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
        text
    } else {
        "https://$text"
    }
}
