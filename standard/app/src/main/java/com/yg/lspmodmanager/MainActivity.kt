@file:OptIn(ExperimentalMaterial3Api::class)

package com.yg.lspmodmanager

import android.content.Context
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator as MiuixProgress
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixHorizontalDivider
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Surface as MiuixSurface
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.extra.SuperDialog
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

enum class Style { M3, MIU }

private enum class ButtonTone { Primary, Container, Danger, Neutral }

private const val ALL_KEY = "__all__"
private const val STATUS_SUCCESS = 0
private const val STATUS_FAIL = 1
private const val STATUS_SKIP = 2
private val SAFE_PKG = Regex("[A-Za-z0-9_][A-Za-z0-9_.]*")

private data class ScopeStatus(val kind: Int, val text: String, val detail: String?)

private class StopPlan {
    val seen = HashSet<String>()
    val targets = ArrayList<LspRepository.ScopeApp>()
    val skipped = ArrayList<LspRepository.ScopeApp>()
    val skipReasons = HashMap<String, String>()
}

private class StopResult(
    val code: Int,
    val userId: Int,
    val pkg: String,
    val message: String,
    val ok: Boolean
)

private data class VisibleModule(
    val module: LspRepository.ModuleInfo,
    val scopes: List<LspRepository.ScopeApp>,
    val expanded: Boolean,
    val searching: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("lspmodmanager", MODE_PRIVATE)
        setContent {
            val app = LocalContext.current.applicationContext
            val state = remember { LspState(app) }
            val iconStore = remember { IconStore(app) }
            var style by remember {
                mutableStateOf(
                    if ("miuix".equals(prefs.getString("style", "m3"), ignoreCase = true)) Style.MIU else Style.M3
                )
            }
            DisposableEffect(Unit) { onDispose { state.destroy() } }
            LaunchedEffect(Unit) { state.loadModules() }
            val dark = isSystemInDarkTheme()
            val scheme = remember(dark) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (dark) dynamicDarkColorScheme(app) else dynamicLightColorScheme(app)
                } else {
                    if (dark) darkColorScheme() else lightColorScheme()
                }
            }
            MaterialTheme(colorScheme = scheme) {
                val controller = remember { ThemeController(ColorSchemeMode.System) }
                val toggle = {
                    val next = if (style == Style.M3) Style.MIU else Style.M3
                    style = next
                    prefs.edit().putString("style", if (next == Style.MIU) "miuix" else "m3").apply()
                }
                if (style == Style.MIU) {
                    MiuixTheme(controller = controller) {
                        LspRoot(state, style, iconStore, toggle)
                    }
                } else {
                    LspRoot(state, style, iconStore, toggle)
                }
            }
        }
    }
}

class IconStore(private val app: Context) {
    private val cache = HashMap<String, ImageBitmap?>()
    private val defaultIcon: Drawable? = app.packageManager.defaultActivityIcon

    fun get(pkg: String, apkPath: String?): ImageBitmap? {
        if (cache.containsKey(pkg)) return cache[pkg]
        val pm = app.packageManager
        var d: Drawable? = try {
            pm.getApplicationIcon(pkg)
        } catch (t: Throwable) {
            null
        }
        if (d == null && !apkPath.isNullOrEmpty()) {
            try {
                val ai = pm.getPackageArchiveInfo(apkPath, 0)?.applicationInfo
                if (ai != null) {
                    ai.sourceDir = apkPath
                    ai.publicSourceDir = apkPath
                    d = pm.getApplicationIcon(ai)
                }
            } catch (t: Throwable) {
            }
        }
        if (d == null) d = defaultIcon
        val bmp = try {
            d?.toBitmap(96, 96)?.asImageBitmap()
        } catch (t: Throwable) {
            null
        }
        cache[pkg] = bmp
        return bmp
    }
}

private class LspState(appContext: Context) {
    private val repo = LspRepository(appContext.applicationContext)
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    @Volatile
    private var destroyed = false
    val currentUserId: Int = android.os.Process.myUid() / 100000

    var modules by mutableStateOf<List<LspRepository.ModuleInfo>>(emptyList())
    var scopeRows by mutableStateOf(0)
    var loading by mutableStateOf(false)
    var stopping by mutableStateOf(false)
    var rootConnected by mutableStateOf(false)
    var loadError by mutableStateOf<String?>(null)
    var bannerText by mutableStateOf("准备读取本机 LSPosed 模块…")
    var bannerKind by mutableStateOf("info")
    var details by mutableStateOf<List<String>>(emptyList())
    var expanded by mutableStateOf<Set<String>>(emptySet())
    var statuses by mutableStateOf<Map<String, ScopeStatus>>(emptyMap())
    var activeStopKey by mutableStateOf<String?>(null)
    var activeStopName by mutableStateOf("")
    var stopTotal by mutableStateOf(0)
    var stopDone by mutableStateOf(0)
    var query by mutableStateOf("")

    fun destroy() {
        destroyed = true
        io.shutdownNow()
        ui.removeCallbacksAndMessages(null)
    }

    fun toggleExpanded(pkg: String) {
        expanded = if (pkg in expanded) expanded - pkg else expanded + pkg
    }

    fun loadModules() {
        if (loading || stopping) return
        loading = true
        loadError = null
        bannerText = "正在读取本机 LSPosed 模块配置…"
        bannerKind = "info"
        details = emptyList()
        statuses = emptyMap()
        io.execute {
            try {
                val snapshot = repo.load()
                ui.post { onLoaded(snapshot) }
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                ui.post { onLoadFailed(msg) }
            }
        }
    }

    private fun onLoaded(snapshot: LspRepository.Snapshot) {
        if (destroyed) return
        modules = snapshot.modules
        scopeRows = snapshot.scopeRows
        loading = false
        rootConnected = true
        loadError = null
        statuses = emptyMap()
        details = emptyList()
        val pkgs = modules.map { it.pkg }.toSet()
        expanded = expanded.filter { it in pkgs }.toSet()
        if (modules.isEmpty()) {
            bannerText = "读取成功，LSPosed 中暂时没有模块记录"
            bannerKind = "warn"
        } else {
            bannerText = "已自动读取 ${modules.size} 个模块 · $scopeRows 条作用域，点模块展开查看"
            bannerKind = "info"
        }
    }

    private fun onLoadFailed(message: String) {
        if (destroyed) return
        loading = false
        rootConnected = false
        loadError = message
        statuses = emptyMap()
        details = emptyList()
        if (modules.isEmpty()) {
            bannerText = "读取失败：$message"
            bannerKind = "error"
        } else {
            bannerText = "刷新失败，仍显示上次读取的 ${modules.size} 个模块：$message"
            bannerKind = "warn"
        }
    }

    private fun skipReason(pkg: String?): String? {
        if (pkg == null || !SAFE_PKG.matches(pkg)) return "包名异常"
        if (pkg == "android" || pkg == "system") return "系统核心"
        if (pkg == "com.yg.lspmodmanager") return "本应用"
        return null
    }

    private fun appKey(app: LspRepository.ScopeApp): String = "${app.userId}/${app.pkg}"

    private fun addTarget(plan: StopPlan, app: LspRepository.ScopeApp) {
        val key = appKey(app)
        if (!plan.seen.add(key)) return
        val reason = skipReason(app.pkg)
        if (reason != null) {
            plan.skipped.add(app)
            plan.skipReasons[key] = reason
        } else {
            plan.targets.add(app)
        }
    }

    private fun collectModulePlan(module: LspRepository.ModuleInfo): StopPlan {
        val plan = StopPlan()
        for (app in module.scopes) addTarget(plan, app)
        return plan
    }

    private fun collectAllPlan(): StopPlan {
        val plan = StopPlan()
        for (module in modules) {
            for (app in module.scopes) addTarget(plan, app)
        }
        return plan
    }

    fun countExecutable(module: LspRepository.ModuleInfo): Int {
        val seen = HashSet<String>()
        var count = 0
        for (app in module.scopes) {
            if (skipReason(app.pkg) == null && seen.add(appKey(app))) count++
        }
        return count
    }

    fun allExecutableCount(): Int {
        val seen = HashSet<String>()
        var count = 0
        for (module in modules) {
            for (app in module.scopes) {
                if (skipReason(app.pkg) == null && seen.add(appKey(app))) count++
            }
        }
        return count
    }

    private fun describeTarget(app: LspRepository.ScopeApp?, userId: Int, pkg: String): String {
        val label = app?.label ?: pkg
        val suffix = if (userId != currentUserId) " [用户 $userId]" else ""
        return "$label ($pkg)$suffix"
    }

    private fun describeTarget(app: LspRepository.ScopeApp): String =
        describeTarget(app, app.userId, app.pkg)

    fun requestStop(moduleOrNull: LspRepository.ModuleInfo?) {
        if (loading || stopping || !rootConnected) return
        val plan = if (moduleOrNull == null) collectAllPlan() else collectModulePlan(moduleOrNull)
        val newStatuses = statuses.toMutableMap()
        for (app in plan.skipped) {
            newStatuses[appKey(app)] = ScopeStatus(STATUS_SKIP, "跳过", plan.skipReasons[appKey(app)])
        }
        for (app in plan.targets) {
            newStatuses.remove(appKey(app))
        }
        statuses = newStatuses
        details = emptyList()
        if (plan.targets.isEmpty()) {
            val who = if (moduleOrNull == null) "全部模块" else "「${moduleOrNull.label.orEmpty()}」"
            details = plan.skipped.map { "跳过 · ${describeTarget(it)} · ${plan.skipReasons[appKey(it)] ?: "已跳过"}" }
            bannerText = who + "没有可停止的应用" +
                    (if (plan.skipped.isEmpty()) "" else "，已跳过 ${plan.skipped.size} 个") +
                    (if (details.isEmpty()) "" else "（点按查看）")
            bannerKind = "warn"
            return
        }
        stopping = true
        stopTotal = plan.targets.size
        stopDone = 0
        activeStopKey = moduleOrNull?.pkg ?: ALL_KEY
        activeStopName = if (moduleOrNull == null) "全部模块" else "「${moduleOrNull.label.orEmpty()}」"
        val resultQueue = ConcurrentLinkedQueue<StopResult>()
        bannerText = "正在停止$activeStopName 的作用域应用 0/$stopTotal…"
        bannerKind = "info"
        val script = buildStopScript(plan.targets)
        io.execute {
            var shellResult: RootShell.Result? = null
            var error: String? = null
            try {
                shellResult = RootShell.run(script, 300) { line ->
                    if (line.startsWith("DONE\t")) {
                        val parsed = parseDone(line)
                        if (parsed != null) {
                            resultQueue.add(parsed)
                            ui.post { onStopProgress() }
                        }
                    }
                }
            } catch (t: Throwable) {
                error = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            }
            ui.post { finishStop(moduleOrNull, plan, resultQueue, shellResult, error) }
        }
    }

    private fun onStopProgress() {
        if (destroyed || !stopping) return
        stopDone = minOf(stopDone + 1, stopTotal)
        bannerText = "正在停止$activeStopName 的作用域应用 $stopDone/$stopTotal…"
    }

    private fun finishStop(
        moduleOrNull: LspRepository.ModuleInfo?,
        plan: StopPlan,
        resultQueue: ConcurrentLinkedQueue<StopResult>,
        shellResult: RootShell.Result?,
        error: String?
    ) {
        if (destroyed) return
        stopping = false
        var ok = 0
        var fail = 0
        val seen = HashSet<String>()
        val detailsList = ArrayList<String>()
        val targetMap = HashMap<String, LspRepository.ScopeApp>()
        for (app in plan.targets) targetMap[appKey(app)] = app
        val newStatuses = statuses.toMutableMap()
        for (result in resultQueue) {
            val key = "${result.userId}/${result.pkg}"
            if (!seen.add(key)) continue
            val app = targetMap[key]
            if (result.ok) {
                ok++
                newStatuses[key] = ScopeStatus(STATUS_SUCCESS, "已停止", null)
            } else {
                fail++
                val message = result.message.takeIf { it.isNotBlank() } ?: "am 退出码 ${result.code}"
                newStatuses[key] = ScopeStatus(STATUS_FAIL, "失败", message)
                detailsList.add("✗ ${describeTarget(app, result.userId, result.pkg)} · ${compact(message, 160)}")
            }
        }
        for (app in plan.targets) {
            val key = appKey(app)
            if (seen.contains(key)) continue
            fail++
            val message = when {
                error != null -> error
                shellResult != null && shellResult.code != 0 -> "root 退出码 ${shellResult.code}" +
                        (if (shellResult.output.isEmpty()) "" else "：${compact(shellResult.output, 160)}")
                else -> "未返回执行结果"
            }
            newStatuses[key] = ScopeStatus(STATUS_FAIL, "失败", message)
            detailsList.add("✗ ${describeTarget(app)} · ${compact(message, 160)}")
        }
        for (app in plan.skipped) {
            val reason = plan.skipReasons[appKey(app)]
            detailsList.add("跳过 · ${describeTarget(app)} · ${reason ?: "已跳过"}")
        }
        statuses = newStatuses
        val skip = plan.skipped.size
        val name = if (moduleOrNull == null) "全部模块" else "「${moduleOrNull.label.orEmpty()}」"
        val summary = name + "：已停止 $ok 个" +
                (if (skip > 0) "，跳过 $skip 个" else "") +
                (if (fail > 0) "，失败 $fail 个" else "") +
                (if (detailsList.isEmpty()) "" else "（点按查看）")
        details = detailsList
        bannerText = summary
        bannerKind = if (fail > 0) (if (ok == 0) "error" else "warn") else (if (skip > 0) "warn" else "ok")
        activeStopKey = null
        activeStopName = ""
        stopDone = 0
        stopTotal = 0
    }

    private fun parseDone(line: String): StopResult? {
        val parts = line.split('\t', limit = 5)
        if (parts.size < 4) return null
        val code = parts[1].toIntOrNull() ?: return null
        val user = parts[2].toIntOrNull() ?: return null
        val pkg = parts[3]
        val message = if (parts.size > 4) parts[4].trim() else ""
        val lower = message.lowercase()
        val ok = code == 0 &&
                !lower.contains("error") &&
                !lower.contains("exception") &&
                !lower.contains("unknown package") &&
                !lower.contains("not found") &&
                !lower.contains("permission denial")
        return StopResult(code, user, pkg, message, ok)
    }

    private fun buildStopScript(targets: List<LspRepository.ScopeApp>): String {
        val groups = LinkedHashMap<Int, MutableList<LspRepository.ScopeApp>>()
        for (app in targets) {
            groups.getOrPut(app.userId) { ArrayList() }.add(app)
        }
        val sb = StringBuilder()
        sb.append("export PATH=/system/bin:/system/xbin:\$PATH\n")
        sb.append("nl='\\n'\n")
        for ((user, apps) in groups) {
            val pkgs = apps.joinToString(" ") { "'${it.pkg}'" }
            sb.append("installed=$(/system/bin/pm list packages --user $user 2>/dev/null)\n")
            sb.append("for pkg in $pkgs; do\n")
            sb.append("  case \"\$nl\$installed\$nl\" in\n")
            sb.append("    *\"\${nl}package:\$pkg\${nl}\"*) ;;\n")
            sb.append("    *) printf 'DONE\\t127\\t$user\\t%s\\t%s\\n' \"\$pkg\" \"未安装或该用户不可用\"; continue ;;\n")
            sb.append("  esac\n")
            sb.append("  msg=$(/system/bin/am force-stop --user $user \"\$pkg\" 2>&1)\n")
            sb.append("  rc=\$?\n")
            sb.append("  msg=\$(printf '%s' \"\$msg\" | tr '\\n\\t' '  ')\n")
            sb.append("  printf 'DONE\\t%s\\t$user\\t%s\\t%s\\n' \"\$rc\" \"\$pkg\" \"\$msg\"\n")
            sb.append("done\n")
        }
        return sb.toString()
    }
}

private fun compact(value: String?, max: Int): String {
    if (value == null) return ""
    val text = value.replace('\n', ' ').replace('\r', ' ').trim()
    return if (text.length <= max) text else text.substring(0, max) + "…"
}

private fun visibleModules(state: LspState): List<VisibleModule> {
    val q = state.query.trim().lowercase()
    val result = ArrayList<VisibleModule>()
    for (m in state.modules) {
        val label = m.label.orEmpty()
        val moduleHit = q.isEmpty() || label.lowercase().contains(q) || m.pkg.lowercase().contains(q)
        val scopes = if (q.isEmpty() || moduleHit) {
            m.scopes
        } else {
            m.scopes.filter { it.label.orEmpty().lowercase().contains(q) || it.pkg.lowercase().contains(q) }
        }
        if (q.isNotEmpty() && !moduleHit && scopes.isEmpty()) continue
        result.add(VisibleModule(m, scopes, q.isNotEmpty() || m.pkg in state.expanded, q.isNotEmpty()))
    }
    return result
}

private data class Palette(
    val surface: Color,
    val background: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceHighest: Color,
    val outlineVariant: Color
)

@Composable
private fun currentPalette(style: Style): Palette {
    if (style == Style.M3) {
        val c = MaterialTheme.colorScheme
        return Palette(
            surface = c.surface,
            background = c.surface,
            onSurface = c.onSurface,
            onSurfaceVariant = c.onSurfaceVariant,
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer,
            onPrimaryContainer = c.onPrimaryContainer,
            error = c.error,
            errorContainer = c.errorContainer,
            onErrorContainer = c.onErrorContainer,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.tertiary,
            tertiaryContainer = c.tertiaryContainer,
            onTertiaryContainer = c.onTertiaryContainer,
            surfaceContainer = c.surfaceContainerLow,
            surfaceContainerHigh = c.surfaceContainerHigh,
            surfaceHighest = c.surfaceContainerHighest,
            outlineVariant = c.outlineVariant
        )
    }
    val c = MiuixTheme.colorScheme
    return Palette(
        surface = c.surface,
        background = c.background,
        onSurface = c.onSurface,
        onSurfaceVariant = c.onBackgroundVariant,
        primary = c.primary,
        onPrimary = c.onPrimary,
        primaryContainer = c.primaryContainer,
        onPrimaryContainer = c.onPrimaryContainer,
        error = c.error,
        errorContainer = c.errorContainer,
        onErrorContainer = c.onErrorContainer,
        secondaryContainer = c.secondaryContainer,
        onSecondaryContainer = c.onSecondaryContainer,
        tertiary = c.onBackgroundVariant,
        tertiaryContainer = c.tertiaryContainer,
        onTertiaryContainer = c.onTertiaryContainer,
        surfaceContainer = c.surfaceContainer,
        surfaceContainerHigh = c.surfaceContainerHigh,
        surfaceHighest = c.surfaceContainerHighest,
        outlineVariant = c.dividerLine
    )
}

@Composable
private fun LspRoot(state: LspState, style: Style, iconStore: IconStore, onToggleStyle: () -> Unit) {
    val pal = currentPalette(style)
    val detailsDialog = remember { mutableStateOf(false) }
    val items = visibleModules(state)
    val subtitle = when {
        state.loading -> "正在读取本机 LSPosed 模块…"
        state.rootConnected -> "Root 已连接 · ${state.modules.size} 个模块 · ${state.scopeRows} 条作用域"
        state.modules.isNotEmpty() -> "Root 未连接 · 显示上次读取结果"
        else -> "Root 未连接"
    }
    val allCount = remember(state.modules) { state.allExecutableCount() }
    when (style) {
        Style.M3 -> {
            Scaffold(
                containerColor = pal.surface,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                "LSP 模块管家",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 20.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = { AppBarActions(state, style, pal, onToggleStyle) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = pal.surface,
                            titleContentColor = pal.onSurface,
                            actionIconContentColor = pal.onSurfaceVariant
                        )
                    )
                }
            ) { inner ->
                LspBody(state, style, pal, iconStore, items, subtitle, allCount, inner) {
                    detailsDialog.value = true
                }
            }
            if (detailsDialog.value) {
                AlertDialog(
                    onDismissRequest = { detailsDialog.value = false },
                    title = { Text("操作结果", fontWeight = FontWeight.SemiBold, fontSize = 20.sp) },
                    text = {
                        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                            state.details.forEach { line ->
                                Text(
                                    line,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { detailsDialog.value = false }) { Text("知道了") }
                    },
                    containerColor = pal.surfaceContainerHigh
                )
            }
        }
        Style.MIU -> {
            MiuixScaffold(
                containerColor = pal.background,
                topBar = {
                    SmallTopAppBar(
                        title = "LSP 模块管家",
                        color = pal.surface,
                        actions = { AppBarActions(state, style, pal, onToggleStyle) }
                    )
                }
            ) { inner ->
                LspBody(state, style, pal, iconStore, items, subtitle, allCount, inner) {
                    detailsDialog.value = true
                }
            }
            SuperDialog(
                show = detailsDialog,
                title = "操作结果",
                backgroundColor = pal.surfaceContainerHigh,
                onDismissRequest = { detailsDialog.value = false }
            ) {
                Column {
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                        state.details.forEach { line ->
                            MiuixText(
                                text = line,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = pal.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth()) {
                        MiuixTextButton(
                            text = "知道了",
                            onClick = { detailsDialog.value = false },
                            modifier = Modifier.weight(1f),
                            colors = MiuixButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBarActions(state: LspState, style: Style, pal: Palette, onToggleStyle: () -> Unit) {
    val refreshEnabled = !state.loading && !state.stopping
    val styleLabel = if (style == Style.M3) "M3" else "MIUIX"
    if (style == Style.M3) {
        IconButton(onClick = { state.loadModules() }, enabled = refreshEnabled) {
            Image(
                painter = painterResource(R.drawable.ic_refresh_24),
                contentDescription = if (state.loading) "正在读取 LSPosed 模块" else "重新读取 LSPosed 模块",
                modifier = Modifier.size(22.dp),
                colorFilter = ColorFilter.tint(pal.onSurfaceVariant.copy(alpha = if (refreshEnabled) 1f else 0.38f))
            )
        }
        FilledTonalButton(
            onClick = onToggleStyle,
            modifier = Modifier.height(36.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = pal.secondaryContainer,
                contentColor = pal.onSecondaryContainer
            )
        ) {
            Text(styleLabel, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        MiuixIconButton(
            onClick = { state.loadModules() },
            enabled = refreshEnabled,
            modifier = Modifier.size(44.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_refresh_24),
                contentDescription = if (state.loading) "正在读取 LSPosed 模块" else "重新读取 LSPosed 模块",
                modifier = Modifier.size(22.dp),
                colorFilter = ColorFilter.tint(pal.onSurfaceVariant.copy(alpha = if (refreshEnabled) 1f else 0.38f))
            )
        }
        MiuixTextButton(
            text = styleLabel,
            onClick = onToggleStyle,
            modifier = Modifier.height(36.dp),
            minHeight = 36.dp,
            minWidth = 58.dp,
            insideMargin = PaddingValues(horizontal = 10.dp),
            cornerRadius = 14.dp,
            colors = MiuixButtonDefaults.textButtonColors(
                color = MiuixTheme.colorScheme.secondaryContainer,
                disabledColor = MiuixTheme.colorScheme.disabledSecondaryVariant,
                textColor = pal.onSecondaryContainer,
                disabledTextColor = MiuixTheme.colorScheme.disabledOnSecondaryVariant
            )
        )
    }
}

@Composable
private fun LspBody(
    state: LspState,
    style: Style,
    pal: Palette,
    iconStore: IconStore,
    items: List<VisibleModule>,
    subtitle: String,
    allCount: Int,
    inner: PaddingValues,
    onShowDetails: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(inner)
            .padding(horizontal = 16.dp)
    ) {
        AppText(
            style, subtitle, pal.onSurfaceVariant, 12.5.sp,
            modifier = Modifier.padding(top = 6.dp), maxLines = 2
        )
        val globalBusy = state.stopping && state.activeStopKey == ALL_KEY
        val globalText = when {
            state.loading -> "正在读取模块…"
            !state.rootConnected -> if (state.modules.isEmpty()) "读取失败，点刷新重试" else "Root 未连接，点刷新重试"
            globalBusy -> "正在停止全部作用域应用 ${state.stopDone}/${state.stopTotal}"
            state.stopping -> "正在停止其他任务…"
            allCount == 0 -> if (state.modules.isEmpty()) "没有可停止的应用" else "暂无可停止的作用域应用"
            else -> "一键停止全部作用域应用 · $allCount"
        }
        val globalEnabled = !state.loading && state.rootConnected && !state.stopping && allCount > 0
        AppButton(
            style, pal, globalText, { state.requestStop(null) },
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            enabled = globalEnabled,
            tone = if (globalBusy) ButtonTone.Container else ButtonTone.Primary,
            heightDp = 50
        )
        if (state.bannerText.isNotEmpty()) {
            AppBanner(state, style, pal, Modifier.padding(top = 12.dp), onShowDetails)
        }
        if (!(state.modules.isEmpty() && !state.loading)) {
            SearchInput(state, style, pal, Modifier.padding(top = 12.dp))
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                state.loading && state.modules.isEmpty() -> item { LoadingCard(style, pal) }
                state.modules.isEmpty() -> item { EmptyCard(state, style, pal) }
                items.isEmpty() -> item { NoMatchCard(style, pal) }
                else -> items(items) { vm ->
                    ModuleCard(state, style, pal, vm, iconStore)
                }
            }
        }
    }
}

@Composable
private fun SearchInput(state: LspState, style: Style, pal: Palette, modifier: Modifier = Modifier) {
    val enabled = !state.loading
    if (style == Style.M3) {
        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.5.sp, color = pal.onSurface),
            placeholder = {
                Text("搜索模块、包名或作用域应用", fontSize = 14.5.sp, color = pal.onSurfaceVariant)
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_search_24),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = pal.onSurfaceVariant
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = pal.primary,
                unfocusedBorderColor = pal.outlineVariant,
                focusedContainerColor = pal.surfaceContainer,
                unfocusedContainerColor = pal.surfaceContainer,
                cursorColor = pal.primary
            )
        )
    } else {
        MiuixTextField(
            value = state.query,
            onValueChange = { state.query = it },
            modifier = modifier.fillMaxWidth().height(52.dp),
            insideMargin = DpSize(16.dp, 14.dp),
            cornerRadius = 16.dp,
            label = "搜索模块、包名或作用域应用",
            useLabelAsPlaceholder = true,
            enabled = enabled,
            singleLine = true,
            maxLines = 1,
            textStyle = MiuixTheme.textStyles.main.copy(fontSize = 14.5.sp, color = pal.onSurface)
        )
    }
}

@Composable
private fun AppBanner(
    state: LspState,
    style: Style,
    pal: Palette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val fill = when (state.bannerKind) {
        "ok" -> pal.primaryContainer
        "warn" -> pal.tertiaryContainer
        "error" -> pal.errorContainer
        else -> pal.secondaryContainer
    }
    val fg = when (state.bannerKind) {
        "ok" -> pal.onPrimaryContainer
        "warn" -> pal.onTertiaryContainer
        "error" -> pal.onErrorContainer
        else -> pal.onSecondaryContainer
    }
    val clickable = state.details.isNotEmpty() && !state.loading && !state.stopping
    val shape = RoundedCornerShape(16.dp)
    val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            AppText(style, state.bannerText, fg, 13.sp, lineHeight = 18.sp)
        }
    }
    if (clickable) {
        if (style == Style.M3) {
            Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = fg) { content() }
        } else {
            MiuixSurface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = fg) { content() }
        }
    } else {
        if (style == Style.M3) {
            Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = fg) { content() }
        } else {
            MiuixSurface(modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = fg) { content() }
        }
    }
}

@Composable
private fun AppCard(
    style: Style,
    pal: Palette,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    if (style == Style.M3) {
        if (onClick != null) {
            Card(
                onClick = onClick,
                modifier = modifier,
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = pal.surfaceContainer)
            ) { content() }
        } else {
            Card(
                modifier = modifier,
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = pal.surfaceContainer)
            ) { content() }
        }
    } else {
        MiuixCard(
            modifier = modifier,
            cornerRadius = 24.dp,
            insideMargin = PaddingValues(0.dp),
            colors = MiuixCardDefaults.defaultColors(color = pal.surfaceContainer, contentColor = pal.onSurface),
            onClick = onClick
        ) { content() }
    }
}

@Composable
private fun AppButton(
    style: Style,
    pal: Palette,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ButtonTone = ButtonTone.Primary,
    heightDp: Int = 48
) {
    if (style == Style.M3) {
        val colors = when (tone) {
            ButtonTone.Primary -> ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary)
            ButtonTone.Container -> ButtonDefaults.buttonColors(containerColor = pal.primaryContainer, contentColor = pal.onPrimaryContainer)
            ButtonTone.Danger -> ButtonDefaults.buttonColors(containerColor = pal.errorContainer, contentColor = pal.onErrorContainer)
            ButtonTone.Neutral -> ButtonDefaults.buttonColors(containerColor = pal.secondaryContainer, contentColor = pal.onSecondaryContainer)
        }
        Button(
            onClick = onClick,
            modifier = modifier.height(heightDp.dp),
            enabled = enabled,
            shape = RoundedCornerShape(24.dp),
            colors = colors,
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Text(
                text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        val bg = when (tone) {
            ButtonTone.Primary -> pal.primary
            ButtonTone.Container -> pal.primaryContainer
            ButtonTone.Danger -> pal.errorContainer
            ButtonTone.Neutral -> pal.secondaryContainer
        }
        val fg = when (tone) {
            ButtonTone.Primary -> pal.onPrimary
            ButtonTone.Container -> pal.onPrimaryContainer
            ButtonTone.Danger -> pal.onErrorContainer
            ButtonTone.Neutral -> pal.onSecondaryContainer
        }
        MiuixButton(
            onClick = onClick,
            modifier = modifier.height(heightDp.dp),
            enabled = enabled,
            cornerRadius = 16.dp,
            colors = MiuixButtonDefaults.buttonColors(
                color = bg,
                disabledColor = MiuixTheme.colorScheme.disabledSecondaryVariant
            ),
            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            MiuixText(
                text = text,
                color = if (enabled) fg else MiuixTheme.colorScheme.disabledOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AppTextButton(
    style: Style,
    pal: Palette,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = pal.primary
) {
    if (style == Style.M3) {
        TextButton(
            onClick = onClick,
            modifier = modifier.height(44.dp),
            contentPadding = PaddingValues(horizontal = 10.dp)
        ) {
            Text(text, color = color, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    } else {
        MiuixTextButton(
            text = text,
            onClick = onClick,
            modifier = modifier.height(44.dp),
            minHeight = 44.dp,
            minWidth = 0.dp,
            insideMargin = PaddingValues(horizontal = 12.dp),
            cornerRadius = 14.dp,
            colors = MiuixButtonDefaults.textButtonColors(
                color = Color.Transparent,
                disabledColor = Color.Transparent,
                textColor = color,
                disabledTextColor = MiuixTheme.colorScheme.disabledOnSecondaryVariant
            )
        )
    }
}

@Composable
private fun AppText(
    style: Style,
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null
) {
    if (style == Style.M3) {
        Text(
            text = text, modifier = modifier, color = color, fontSize = fontSize,
            fontWeight = fontWeight, maxLines = maxLines, overflow = overflow,
            lineHeight = lineHeight, textAlign = textAlign
        )
    } else {
        MiuixText(
            text = text, modifier = modifier, color = color, fontSize = fontSize,
            fontWeight = fontWeight, maxLines = maxLines, overflow = overflow,
            lineHeight = lineHeight, textAlign = textAlign
        )
    }
}

@Composable
private fun AppIcon(pkg: String, apkPath: String?, sizeDp: Int, iconStore: IconStore, pal: Palette) {
    val bmp = remember(pkg, apkPath) { iconStore.get(pkg, apkPath) }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape((sizeDp / 5).dp)),
            contentScale = ContentScale.Fit
        )
    } else {
        Box(Modifier.size(sizeDp.dp).clip(RoundedCornerShape((sizeDp / 5).dp)).background(pal.primaryContainer))
    }
}

@Composable
private fun AppDivider(style: Style, pal: Palette) {
    if (style == Style.M3) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 10.dp),
            thickness = 1.dp,
            color = pal.outlineVariant
        )
    } else {
        MiuixHorizontalDivider(
            modifier = Modifier.padding(horizontal = 10.dp),
            thickness = 1.dp,
            color = pal.outlineVariant
        )
    }
}

@Composable
private fun LoadingCard(style: Style, pal: Palette) {
    AppCard(style, pal, Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (style == Style.M3) {
                CircularProgressIndicator(color = pal.primary, modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
            } else {
                MiuixProgress(modifier = Modifier.size(32.dp), size = 32.dp, strokeWidth = 3.dp)
            }
            AppText(
                style, "正在自动读取 LSPosed 配置…", pal.onSurfaceVariant, 13.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
        }
    }
}

@Composable
private fun EmptyCard(state: LspState, style: Style, pal: Palette) {
    AppCard(style, pal, Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            if (state.loadError != null) {
                AppText(style, "读取失败", pal.error, 16.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    style, "原因：${state.loadError}", pal.onSurfaceVariant, 13.sp,
                    modifier = Modifier.padding(top = 10.dp), lineHeight = 19.sp
                )
                AppText(
                    style, "请确认已允许本应用使用 root、LSPosed 正在运行，然后重新读取。",
                    pal.onSurfaceVariant, 12.5.sp, modifier = Modifier.padding(top = 8.dp), lineHeight = 18.sp
                )
                AppButton(
                    style, pal, "重新读取", { if (!state.loading && !state.stopping) state.loadModules() },
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp), heightDp = 48
                )
            } else {
                AppText(style, "还没有模块", pal.onSurface, 16.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    style, "LSPosed 配置里没有模块记录。安装并启用模块后点刷新。",
                    pal.onSurfaceVariant, 13.sp, modifier = Modifier.padding(top = 10.dp), lineHeight = 19.sp
                )
                AppButton(
                    style, pal, "刷新", { if (!state.loading && !state.stopping) state.loadModules() },
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp), heightDp = 48
                )
            }
        }
    }
}

@Composable
private fun NoMatchCard(style: Style, pal: Palette) {
    AppCard(style, pal, Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(24.dp)) {
            AppText(
                style, "没有匹配的模块或作用域应用", pal.onSurfaceVariant, 13.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ModuleCard(
    state: LspState,
    style: Style,
    pal: Palette,
    item: VisibleModule,
    iconStore: IconStore
) {
    val module = item.module
    val label = module.label.orEmpty()
    AppCard(
        style, pal,
        modifier = Modifier.fillMaxWidth(),
        onClick = if (!item.searching) {
            { state.toggleExpanded(module.pkg) }
        } else null
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(module.pkg, module.apkPath, 44, iconStore, pal)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    AppText(
                        style, label, pal.onSurface, 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    AppText(
                        style, module.pkg, pal.onSurfaceVariant, 11.sp,
                        modifier = Modifier.padding(top = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val chipShape = RoundedCornerShape(if (style == Style.MIU) 100.dp else 8.dp)
                    Box(
                        Modifier
                            .clip(chipShape)
                            .background(if (module.enabled) pal.primaryContainer else pal.surfaceHighest)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        AppText(
                            style,
                            if (module.enabled) "已启用" else "未启用",
                            if (module.enabled) pal.onPrimaryContainer else pal.onSurfaceVariant,
                            11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                        )
                    }
                    if (!item.searching) {
                        Image(
                            painter = painterResource(
                                if (item.expanded) R.drawable.ic_expand_less_24 else R.drawable.ic_expand_more_24
                            ),
                            contentDescription = null,
                            modifier = Modifier.padding(start = 4.dp).size(22.dp),
                            colorFilter = ColorFilter.tint(pal.onSurfaceVariant)
                        )
                    }
                }
            }
            var meta = "作用域 ${module.scopes.size} 个应用"
            if (item.searching && item.scopes.size != module.scopes.size) {
                meta += " · 当前显示 ${item.scopes.size} 个"
            }
            if (!module.enabled) meta += " · 模块当前未启用"
            if (!item.expanded && module.scopes.isNotEmpty()) meta += " · 点按展开"
            AppText(
                style, meta, pal.onSurfaceVariant, 12.5.sp,
                modifier = Modifier.padding(top = 10.dp), lineHeight = 18.sp
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val execCount = state.countExecutable(module)
                val busy = state.stopping && state.activeStopKey == module.pkg
                val canStop = !state.loading && state.rootConnected && !state.stopping && execCount > 0
                val stopText = when {
                    busy -> "正在停止 ${state.stopDone}/${state.stopTotal}"
                    module.scopes.isEmpty() -> "无作用域应用"
                    execCount == 0 -> "系统核心已跳过"
                    else -> "停止作用域应用 · $execCount"
                }
                AppButton(
                    style, pal, stopText, { state.requestStop(module) },
                    modifier = Modifier.weight(1f),
                    enabled = canStop,
                    tone = if (busy) ButtonTone.Container else ButtonTone.Danger,
                    heightDp = 44
                )
                if (!item.searching) {
                    Spacer(Modifier.width(6.dp))
                    AppTextButton(
                        style, pal,
                        text = if (item.expanded) "收起" else "展开",
                        onClick = { state.toggleExpanded(module.pkg) },
                        color = pal.primary
                    )
                }
            }
            if (item.expanded) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(pal.surfaceContainerHigh)
                        .padding(6.dp)
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        if (item.scopes.isEmpty()) {
                            AppText(
                                style,
                                if (module.scopes.isEmpty()) "此模块没有作用域应用" else "没有匹配的作用域应用",
                                pal.onSurfaceVariant, 12.5.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                            )
                        } else {
                            item.scopes.forEachIndexed { index, scope ->
                                if (index > 0) AppDivider(style, pal)
                                ScopeRow(state, style, pal, scope, iconStore)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeRow(
    state: LspState,
    style: Style,
    pal: Palette,
    scope: LspRepository.ScopeApp,
    iconStore: IconStore
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(scope.pkg, null, 26, iconStore, pal)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            AppText(
                style, scope.label.orEmpty(), pal.onSurface, 13.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val suffix = if (scope.userId != state.currentUserId) " · 用户 ${scope.userId}" else ""
            AppText(
                style, scope.pkg + suffix, pal.onSurfaceVariant, 11.sp,
                modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        val status = state.statuses["${scope.userId}/${scope.pkg}"]
        if (status != null) {
            Spacer(Modifier.width(8.dp))
            val color = when (status.kind) {
                STATUS_SUCCESS -> pal.primary
                STATUS_FAIL -> pal.error
                else -> pal.tertiary
            }
            AppText(style, status.text, color, 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
