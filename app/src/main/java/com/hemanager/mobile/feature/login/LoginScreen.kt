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
import com.hemanager.mobile.ui.theme.ArchiveMark
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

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

    var verified by rememberSaveable { mutableStateOf(false) }
    var bootstrap by rememberSaveable { mutableStateOf(false) }
    fun changeServer() {
        verified = false
        password = ""
        message = ""
    }
    BackHandler(verified && !busy) { changeServer() }

    fun submit() {
        if (busy) return
        val targetServer = normalizeServerUrl(server)
        if (targetServer.isBlank()) {
            message = "请填写服务器地址"
            return
        }
        if (verified && (username.isBlank() || password.isBlank())) {
            message = "请填写用户名和密码"
            return
        }
        focusManager.clearFocus()
        busy = true
        message = ""
        scope.launch {
            if (!verified) {
                val status = withContext(Dispatchers.IO) { runCatching {
                    ApiClient(targetServer, "").getJsonObject("/auth/status").getBoolean("has_users")
                } }
                busy = false
                status.onSuccess { hasUsers ->
                    server = targetServer
                    bootstrap = !hasUsers
                    verified = true
                }.onFailure { message = it.message ?: "连接失败，请检查服务器地址" }
                return@launch
            }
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
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 720.dp
        Row(Modifier.widthIn(max = if (wide) 880.dp else 460.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(if (wide) 36.dp else 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 36.dp else 0.dp)) {
            if (wide) Column(Modifier.weight(.78f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ArchiveMark(Modifier.size(88.dp))
                Text("HE Manager", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            }
            Surface(Modifier.weight(1f), shape = RoundedCornerShape(28.dp), color = colors.surface) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!wide) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ArchiveMark(Modifier.size(44.dp))
                        Text("HE Manager", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(if (!verified) "连接媒体库" else if (bootstrap) "创建管理员" else "登录媒体库",
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    if (!verified) OutlinedTextField(value = server, onValueChange = { server = it; message = "" },
                        label = { Text("服务器地址") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        trailingIcon = if (serverHistory.isEmpty()) null else {
                            { IconButton(onClick = { showHistory = true }) { Icon(Icons.Default.History, "历史服务器") } }
                        }) else {
                        TextButton(onClick = { changeServer() }, enabled = !busy) { Text("更换服务器 · " + server) }
                        OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("账号") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy, shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy, shape = RoundedCornerShape(14.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }))
                    }
                    if (message.isNotBlank()) Text(message, color = colors.error)
                    Button(onClick = { submit() }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                        Text(if (busy) "连接中…" else if (!verified) "连接服务器" else if (bootstrap) "创建并登录" else "登录")
                    }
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
    val address = value.trim()
    if (address.isEmpty() || address.equals("http://", ignoreCase = true) || address.equals("https://", ignoreCase = true)) {
        return ""
    }
    val text = ApiClient.trimSlash(address)
    return if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
        text
    } else {
        "https://$text"
    }
}
