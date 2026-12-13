package dev.openlist.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.openlist.android.data.model.*
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.ui.theme.BrandAmber
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandEmerald
import dev.openlist.android.ui.theme.BrandIndigo
import dev.openlist.android.ui.theme.BrandRose
import dev.openlist.android.util.FormatUtils
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private enum class AdminSection(val title: String) {
    STORAGES("Storages"),
    USERS("Users"),
    METAS("Metas"),
    SETTINGS("Settings"),
    INDEX_SCAN("Index & Scan"),
    MEDIA_ADMIN("Media Admin"),
    TRANSCODE("Transcode"),
}

@Composable
fun AdminScreen(
    apiClient: OpenListApiClient,
    currentUser: User?,
    onSnackbar: (String) -> Unit,
) {
    var section by remember { mutableStateOf(AdminSection.STORAGES) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenList Management", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        if (currentUser?.isAdmin != true) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(64.dp), tint = BrandAmber)
                Spacer(Modifier.height(12.dp))
                Text("Administrator Access Required", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Sign in with an Admin account to manage Storages, Users, Metas, Settings, Search Index, Media Library, and Transcode Workers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }

        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(AdminSection.entries) { s ->
                    FilterChip(selected = section == s, onClick = { section = s }, label = { Text(s.title) })
                }
            }

            when (section) {
                AdminSection.STORAGES -> AdminStoragesSection(apiClient, onSnackbar)
                AdminSection.USERS -> AdminUsersSection(apiClient, onSnackbar)
                AdminSection.METAS -> AdminMetasSection(apiClient, onSnackbar)
                AdminSection.SETTINGS -> AdminSettingsSection(apiClient, onSnackbar)
                AdminSection.INDEX_SCAN -> AdminIndexScanSection(apiClient, onSnackbar)
                AdminSection.MEDIA_ADMIN -> AdminMediaSection(apiClient, onSnackbar)
                AdminSection.TRANSCODE -> AdminTranscodeSection(apiClient, onSnackbar)
            }
        }
    }
}

// ==================== 1. STORAGES & DYNAMIC DRIVERS ====================

@Composable
private fun AdminStoragesSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var storages by remember { mutableStateOf<List<StorageItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var editingStorage by remember { mutableStateOf<StorageItem?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            runCatching { apiClient.adminListStorages() }
                .onSuccess { storages = it.content.orEmpty() }
                .onFailure { onSnackbar("Load storages failed: ${it.message}") }
            loading = false
        }
    }

    LaunchedEffect(apiClient.serverId) { reload() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = { showCreateDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Storage")
            }
            OutlinedButton(onClick = {
                scope.launch {
                    runCatching { apiClient.adminLoadAllStorages() }
                        .onSuccess { onSnackbar("Reloading all storages..."); reload() }
                }
            }) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reload All")
            }
        }

        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(storages, key = { it.id }) { st ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(st.mountPath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${st.driver} • Status: ${st.status.ifBlank { "unknown" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (st.status.equals("work", true)) BrandEmerald else BrandAmber,
                                )
                            }
                            Switch(
                                checked = !st.disabled,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        runCatching { apiClient.adminSetStorageEnabled(st.id, enabled) }
                                            .onSuccess { reload() }
                                            .onFailure { onSnackbar("Error: ${it.message}") }
                                    }
                                },
                            )
                        }
                        st.mountDetails?.takeIf { it.totalSpace > 0 }?.let { md ->
                            val frac = (md.usedSpace.toFloat() / md.totalSpace.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = BrandCyan)
                            Text(
                                "${FormatUtils.formatBytes(md.usedSpace)} / ${FormatUtils.formatBytes(md.totalSpace)} used (${FormatUtils.formatBytes(md.freeSpace)} free)",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editingStorage = st }) { Text("Edit") }
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { apiClient.adminDeleteStorage(st.id) }
                                        .onSuccess { onSnackbar("Deleted ${st.mountPath}"); reload() }
                                        .onFailure { onSnackbar("Error: ${it.message}") }
                                }
                            }) { Text("Delete", color = BrandRose) }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog || editingStorage != null) {
        StorageEditorDialog(
            apiClient = apiClient,
            initial = editingStorage,
            onDismiss = {
                showCreateDialog = false
                editingStorage = null
            },
            onSave = { updated ->
                showCreateDialog = false
                editingStorage = null
                scope.launch {
                    runCatching {
                        if (updated.id > 0L) apiClient.adminUpdateStorage(updated)
                        else apiClient.adminCreateStorage(updated)
                    }.onSuccess {
                        onSnackbar("Storage saved")
                        reload()
                    }.onFailure { onSnackbar("Save failed: ${it.message}") }
                }
            },
        )
    }
}

@Composable
private fun StorageEditorDialog(
    apiClient: OpenListApiClient,
    initial: StorageItem?,
    onDismiss: () -> Unit,
    onSave: (StorageItem) -> Unit,
) {
    var driverNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedDriver by remember { mutableStateOf(initial?.driver ?: "Local") }
    var driverInfo by remember { mutableStateOf<DriverInfo?>(null) }
    var mountPath by remember { mutableStateOf(initial?.mountPath ?: "/storage") }
    var cacheExpiration by remember { mutableStateOf((initial?.cacheExpiration ?: 30).toString()) }
    var webProxy by remember { mutableStateOf(initial?.webProxy ?: false) }
    var enableSign by remember { mutableStateOf(initial?.enableSign ?: false) }
    var remark by remember { mutableStateOf(initial?.remark ?: "") }
    val additionValues = remember { mutableStateMapOf<String, String>() }
    var driverDropdownExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { driverNames = apiClient.adminListDriverNames() }
        // Hydrate existing addition JSON fields
        initial?.addition?.let { raw ->
            runCatching {
                val obj = Json.parseToJsonElement(raw).jsonObject
                obj.forEach { (k, v) -> additionValues[k] = v.jsonPrimitive.contentOrNull ?: v.toString() }
            }
        }
    }

    LaunchedEffect(selectedDriver) {
        runCatching {
            val info = apiClient.adminGetDriverInfo(selectedDriver)
            driverInfo = info
            info.additional.forEach { field ->
                if (!additionValues.containsKey(field.name)) {
                    additionValues[field.name] = field.default
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) "Edit Storage" else "Mount New Storage") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box {
                    OutlinedTextField(
                        value = selectedDriver,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Driver (${driverNames.size} available)") },
                        trailingIcon = {
                            IconButton(onClick = { driverDropdownExpanded = true }) {
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().clickable { driverDropdownExpanded = true },
                    )
                    DropdownMenu(expanded = driverDropdownExpanded, onDismissRequest = { driverDropdownExpanded = false }) {
                        driverNames.forEach { d ->
                            DropdownMenuItem(
                                text = { Text(d) },
                                onClick = {
                                    selectedDriver = d
                                    driverDropdownExpanded = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(value = mountPath, onValueChange = { mountPath = it }, label = { Text("Mount Path (e.g. /local)") }, singleLine = true)
                OutlinedTextField(value = cacheExpiration, onValueChange = { cacheExpiration = it }, label = { Text("Cache Expiration (min)") }, singleLine = true)
                OutlinedTextField(value = remark, onValueChange = { remark = it }, label = { Text("Remark") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Web Proxy")
                    Switch(checked = webProxy, onCheckedChange = { webProxy = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Enable Sign")
                    Switch(checked = enableSign, onCheckedChange = { enableSign = it })
                }

                // Dynamic driver-specific fields from OpenList backend!
                driverInfo?.additional?.forEach { field ->
                    val current = additionValues[field.name] ?: field.default
                    when (field.type) {
                        "bool" -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(field.name, style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = current.equals("true", true),
                                    onCheckedChange = { additionValues[field.name] = it.toString() },
                                )
                            }
                        }
                        else -> {
                            OutlinedTextField(
                                value = current,
                                onValueChange = { additionValues[field.name] = it },
                                label = { Text("${field.name}${if (field.required) " *" else ""}") },
                                supportingText = if (field.help.isNotBlank()) {
                                    { Text(field.help, maxLines = 2) }
                                } else null,
                                singleLine = field.type != "text",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val addJson = buildJsonObject {
                        driverInfo?.additional?.forEach { f ->
                            val raw = additionValues[f.name] ?: f.default
                            when (f.type) {
                                "bool" -> put(f.name, raw.equals("true", true))
                                "number" -> raw.toLongOrNull()?.let { put(f.name, it) } ?: put(f.name, raw)
                                else -> put(f.name, raw)
                            }
                        }
                    }.toString()
                    val item = (initial ?: StorageItem()).copy(
                        mountPath = mountPath.trim(),
                        driver = selectedDriver,
                        cacheExpiration = cacheExpiration.toIntOrNull() ?: 30,
                        webProxy = webProxy,
                        enableSign = enableSign,
                        remark = remark,
                        addition = addJson,
                    )
                    onSave(item)
                },
                enabled = mountPath.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ==================== 2. USERS MANAGEMENT ====================

@Composable
private fun AdminUsersSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var editingUser by remember { mutableStateOf<User?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            runCatching { apiClient.adminListUsers() }
                .onSuccess { users = it.content.orEmpty() }
                .onFailure { onSnackbar("Load users failed: ${it.message}") }
            loading = false
        }
    }

    LaunchedEffect(apiClient.serverId) { reload() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Button(onClick = { showCreate = true }) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add User")
            }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(users, key = { it.id }) { u ->
                val roleLabel = when (u.role) {
                    2 -> "ADMIN"
                    1 -> "GUEST"
                    else -> "USER"
                }
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(u.username, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("Role: $roleLabel • Base: ${u.basePath} • Disabled: ${u.disabled}", style = MaterialTheme.typography.bodySmall)
                            }
                            AssistChip(onClick = {}, label = { Text(roleLabel) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { editingUser = u }) { Text("Edit") }
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { apiClient.adminCancelUser2FA(u.id) }
                                        .onSuccess { onSnackbar("2FA canceled for ${u.username}") }
                                }
                            }) { Text("Reset 2FA") }
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { apiClient.adminDelUserCache(u.username) }
                                        .onSuccess { onSnackbar("Cleared server cache for ${u.username}") }
                                }
                            }) { Text("Clear Cache") }
                            if (!u.isAdmin && !u.isGuest) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { apiClient.adminDeleteUser(u.id) }
                                            .onSuccess { onSnackbar("Deleted ${u.username}"); reload() }
                                    }
                                }) { Text("Delete", color = BrandRose) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate || editingUser != null) {
        val target = editingUser ?: User(basePath = "/", role = 0, permission = 0)
        var uname by remember(target) { mutableStateOf(target.username) }
        var pwd by remember(target) { mutableStateOf("") }
        var basePath by remember(target) { mutableStateOf(target.basePath) }
        var disabled by remember(target) { mutableStateOf(target.disabled) }
        var permMask by remember(target) { mutableIntStateOf(target.permission) }

        AlertDialog(
            onDismissRequest = { showCreate = false; editingUser = null },
            title = { Text(if (editingUser != null) "Edit User" else "Create User") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(value = uname, onValueChange = { uname = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text("Password (leave blank to keep)") }, singleLine = true)
                    OutlinedTextField(value = basePath, onValueChange = { basePath = it }, label = { Text("Base Path") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Disabled")
                        Switch(checked = disabled, onCheckedChange = { disabled = it })
                    }
                    Text("Permissions", style = MaterialTheme.typography.titleSmall, color = BrandCyan)
                    User.PERMISSION_LABELS.forEach { (bit, label) ->
                        val checked = (permMask and (1 shl bit)) != 0
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                permMask = if (checked) permMask and (1 shl bit).inv() else permMask or (1 shl bit)
                            },
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    permMask = if (isChecked) permMask or (1 shl bit) else permMask and (1 shl bit).inv()
                                },
                            )
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val saved = target.copy(
                        username = uname.trim(),
                        password = pwd,
                        basePath = basePath.ifBlank { "/" },
                        disabled = disabled,
                        permission = permMask,
                    )
                    showCreate = false
                    editingUser = null
                    scope.launch {
                        runCatching {
                            if (saved.id > 0L) apiClient.adminUpdateUser(saved) else apiClient.adminCreateUser(saved)
                        }.onSuccess { onSnackbar("User saved"); reload() }
                            .onFailure { onSnackbar("Error: ${it.message}") }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false; editingUser = null }) { Text("Cancel") } },
        )
    }
}

// ==================== 3. METAS MANAGEMENT ====================

@Composable
private fun AdminMetasSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var metas by remember { mutableStateOf<List<MetaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var editingMeta by remember { mutableStateOf<MetaItem?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            runCatching { apiClient.adminListMetas() }.onSuccess { metas = it.content.orEmpty() }
            loading = false
        }
    }

    LaunchedEffect(apiClient.serverId) { reload() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Button(onClick = { showCreate = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Meta Rule")
            }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(metas, key = { it.id }) { m ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(m.path, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Password: ${if (m.password.isNotBlank()) "Protected" else "None"} • Write: ${m.write} • Hide rules: ${m.hide.ifBlank { "None" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editingMeta = m }) { Text("Edit") }
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { apiClient.adminDeleteMeta(m.id) }
                                        .onSuccess { onSnackbar("Deleted meta"); reload() }
                                }
                            }) { Text("Delete", color = BrandRose) }
                        }
                    }
                }
            }
        }
    }

    if (showCreate || editingMeta != null) {
        val target = editingMeta ?: MetaItem(path = "/")
        var path by remember(target) { mutableStateOf(target.path) }
        var password by remember(target) { mutableStateOf(target.password) }
        var write by remember(target) { mutableStateOf(target.write) }
        var hide by remember(target) { mutableStateOf(target.hide) }
        var readme by remember(target) { mutableStateOf(target.readme) }
        var header by remember(target) { mutableStateOf(target.header) }

        AlertDialog(
            onDismissRequest = { showCreate = false; editingMeta = null },
            title = { Text(if (editingMeta != null) "Edit Meta" else "Create Meta") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Path") }, singleLine = true)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Folder Password") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow Write")
                        Switch(checked = write, onCheckedChange = { write = it })
                    }
                    OutlinedTextField(value = hide, onValueChange = { hide = it }, label = { Text("Hide Regex (one per line)") }, maxLines = 3)
                    OutlinedTextField(value = header, onValueChange = { header = it }, label = { Text("Header Markdown") }, maxLines = 3)
                    OutlinedTextField(value = readme, onValueChange = { readme = it }, label = { Text("README Markdown") }, maxLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val saved = target.copy(path = path.trim(), password = password, write = write, hide = hide, readme = readme, header = header)
                    showCreate = false
                    editingMeta = null
                    scope.launch {
                        runCatching {
                            if (saved.id > 0L) apiClient.adminUpdateMeta(saved) else apiClient.adminCreateMeta(saved)
                        }.onSuccess { onSnackbar("Meta saved"); reload() }
                            .onFailure { onSnackbar("Error: ${it.message}") }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false; editingMeta = null }) { Text("Cancel") } },
        )
    }
}

// ==================== 4. SERVER SETTINGS ====================

@Composable
private fun AdminSettingsSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var selectedGroup by remember { mutableStateOf(SettingGroup.SITE) }
    var settings by remember { mutableStateOf<List<SettingItem>>(emptyList()) }
    val editedValues = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(true) }

    fun loadGroup(group: SettingGroup) {
        scope.launch {
            loading = true
            runCatching { apiClient.adminListSettings(group.id) }
                .onSuccess { list ->
                    settings = list.filterNot { it.isDeprecated }
                    editedValues.clear()
                    settings.forEach { editedValues[it.key] = it.value }
                }
                .onFailure { onSnackbar("Load settings failed: ${it.message}") }
            loading = false
        }
    }

    LaunchedEffect(selectedGroup, apiClient.serverId) { loadGroup(selectedGroup) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(SettingGroup.entries) { grp ->
                FilterChip(selected = selectedGroup == grp, onClick = { selectedGroup = grp }, label = { Text(grp.title) })
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = {
                val updated = settings.filterNot { it.isReadOnly }.map {
                    it.copy(value = editedValues[it.key] ?: it.value)
                }
                scope.launch {
                    runCatching { apiClient.adminSaveSettings(updated) }
                        .onSuccess { onSnackbar("Saved ${selectedGroup.title} settings") }
                        .onFailure { onSnackbar("Save failed: ${it.message}") }
                }
            }) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Changes")
            }
            if (selectedGroup == SettingGroup.GLOBAL) {
                OutlinedButton(onClick = {
                    scope.launch {
                        runCatching { apiClient.adminResetToken() }
                            .onSuccess { onSnackbar("API Token reset successfully") }
                            .onFailure { onSnackbar("Reset failed: ${it.message}") }
                    }
                }) { Text("Reset Token") }
            }
        }

        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(settings, key = { it.key }) { item ->
                val value = editedValues[item.key] ?: item.value
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.key, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (item.help.isNotBlank()) {
                            Text(item.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when (item.type) {
                            "bool" -> {
                                Switch(
                                    checked = value.equals("true", true),
                                    enabled = !item.isReadOnly,
                                    onCheckedChange = { editedValues[item.key] = it.toString() },
                                )
                            }
                            else -> {
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { editedValues[item.key] = it },
                                    enabled = !item.isReadOnly,
                                    singleLine = item.type != "text",
                                    maxLines = if (item.type == "text") 5 else 1,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== 5. SEARCH INDEX & MANUAL SCAN ====================

@Composable
private fun AdminIndexScanSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var indexProgress by remember { mutableStateOf<IndexProgress?>(null) }
    var scanProgress by remember { mutableStateOf<ScanProgress?>(null) }
    var scanPath by remember { mutableStateOf("/") }

    fun refresh() {
        scope.launch {
            runCatching { indexProgress = apiClient.adminIndexProgress() }
            runCatching { scanProgress = apiClient.adminScanProgress() }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Search Index", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Indexed objects: ${indexProgress?.objCount ?: 0} • Done: ${indexProgress?.isDone ?: true}")
                if (!indexProgress?.error.isNullOrBlank()) {
                    Text(indexProgress?.error.orEmpty(), color = BrandRose, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminBuildIndex() }
                                .onSuccess { onSnackbar("Index build started"); refresh() }
                                .onFailure { onSnackbar("Error: ${it.message}") }
                        }
                    }) { Text("Build") }
                    FilledTonalButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminUpdateIndex() }
                                .onSuccess { onSnackbar("Index update started"); refresh() }
                        }
                    }) { Text("Update") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminStopIndex() }.onSuccess { onSnackbar("Stopped"); refresh() }
                        }
                    }) { Text("Stop") }
                    TextButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminClearIndex() }.onSuccess { onSnackbar("Cleared"); refresh() }
                        }
                    }) { Text("Clear", color = BrandRose) }
                }
            }
        }

        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Manual Directory Scan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Scanned objects: ${scanProgress?.objCount ?: 0} • Done: ${scanProgress?.isDone ?: true}")
                OutlinedTextField(value = scanPath, onValueChange = { scanPath = it }, label = { Text("Scan Path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminStartScan(scanPath.ifBlank { "/" }) }
                                .onSuccess { onSnackbar("Scan started"); refresh() }
                                .onFailure { onSnackbar("Error: ${it.message}") }
                        }
                    }) { Text("Start Scan") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminStopScan() }.onSuccess { onSnackbar("Scan stopped"); refresh() }
                        }
                    }) { Text("Stop") }
                    TextButton(onClick = { refresh() }) { Text("Refresh Status") }
                }
            }
        }
    }
}

// ==================== 6. MEDIA LIBRARY ADMIN ====================

@Composable
private fun AdminMediaSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var configs by remember { mutableStateOf<List<MediaConfig>>(emptyList()) }
    var scanPaths by remember { mutableStateOf<List<MediaScanPath>>(emptyList()) }
    var showAddPath by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            configs = apiClient.adminListMediaConfigs()
            scanPaths = apiClient.adminListMediaScanPaths()
        }
    }

    LaunchedEffect(Unit) { reload() }

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showAddPath = true }) { Text("Add Scan Path") }
                OutlinedButton(onClick = {
                    scope.launch {
                        runCatching { apiClient.adminDeleteInvalidMedia() }
                            .onSuccess { onSnackbar("Cleaned invalid media entries") }
                    }
                }) { Text("Clean Invalid") }
            }
        }

        items(configs, key = { it.mediaType }) { cfg ->
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(cfg.mediaType.uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Switch(
                            checked = cfg.enabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    runCatching { apiClient.adminSaveMediaConfig(cfg.mediaType, enabled) }
                                        .onSuccess { reload() }
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            scope.launch {
                                runCatching { apiClient.adminStartMediaScan(cfg.mediaType) }
                                    .onSuccess { onSnackbar("Started ${cfg.mediaType} scan") }
                            }
                        }) { Text("Scan Now") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { apiClient.adminStartMediaScrape(cfg.mediaType) }
                                    .onSuccess { onSnackbar("Started ${cfg.mediaType} metadata scrape") }
                            }
                        }) { Text("Scrape Metadata") }
                    }
                }
            }
        }

        items(scanPaths, key = { it.id }) { sp ->
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${sp.name.ifBlank { sp.path }} (${sp.mediaType})", fontWeight = FontWeight.SemiBold)
                        Text(sp.path, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminDeleteMediaScanPath(sp.id) }.onSuccess { reload() }
                        }
                    }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = BrandRose) }
                }
            }
        }
    }

    if (showAddPath) {
        var type by remember { mutableStateOf("video") }
        var name by remember { mutableStateOf("") }
        var path by remember { mutableStateOf("/") }
        AlertDialog(
            onDismissRequest = { showAddPath = false },
            title = { Text("Add Media Scan Path") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("video", "music", "image", "book").forEach { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("OpenList Path") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showAddPath = false
                    scope.launch {
                        runCatching { apiClient.adminCreateMediaScanPath(type, name.trim(), path.trim()) }
                            .onSuccess { onSnackbar("Added scan path"); reload() }
                            .onFailure { onSnackbar("Error: ${it.message}") }
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddPath = false }) { Text("Cancel") } },
        )
    }
}

// ==================== 7. TRANSCODE WORKERS & JOBS ====================

@Composable
private fun AdminTranscodeSection(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var workers by remember { mutableStateOf<List<TranscodeWorker>>(emptyList()) }
    var jobs by remember { mutableStateOf<List<TranscodeJob>>(emptyList()) }

    fun reload() {
        scope.launch {
            workers = apiClient.adminListTranscodeWorkers()
            jobs = apiClient.adminListTranscodeJobs()
        }
    }

    LaunchedEffect(Unit) { reload() }

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Transcode Workers (${workers.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { reload() }) { Text("Refresh") }
            }
        }
        items(workers, key = { it.id }) { w ->
            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("${w.name} (${w.version})", fontWeight = FontWeight.Bold)
                    Text("HW Accel: ${w.hwaccel.ifBlank { "CPU" }} • Running: ${w.running}/${w.capacity} • Free: ${w.freeSlots}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Text("Transcode Jobs (${jobs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(jobs, key = { it.id }) { j ->
            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(j.path, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text("Status: ${j.status} • Worker: ${j.workerId}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.adminCancelTranscodeJob(j.id) }
                                .onSuccess { onSnackbar("Canceled job"); reload() }
                        }
                    }) { Text("Cancel", color = BrandRose) }
                }
            }
        }
    }
}
