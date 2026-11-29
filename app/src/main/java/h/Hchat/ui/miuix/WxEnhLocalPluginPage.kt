package h.Hchat.ui.miuix

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.script.ScriptPluginRuntime
import h.Hchat.hooks.items.script.WxEnhLocalPluginFiles
import h.Hchat.ui.FeatureSettingsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed class WxEnhLocalPluginRoute {
    object Home : WxEnhLocalPluginRoute()
    object Manager : WxEnhLocalPluginRoute()
    data class Editor(val plugin: ScriptPluginRuntime.ScriptPlugin) : WxEnhLocalPluginRoute()
}

/** Complete local-only route: existing runtime, ZIP manager and README/settings UI are reused. */
@Composable
internal fun WxEnhLocalPluginPage(context: Context, provider: FeatureSettingsProvider, onBack: () -> Unit) {
    var route by remember { mutableStateOf<WxEnhLocalPluginRoute>(WxEnhLocalPluginRoute.Home) }
    var readme by remember { mutableStateOf<ScriptPluginRuntime.ScriptPlugin?>(null) }
    val listState = rememberLazyListState()
    SettingsRouteTransition(
        targetState = route,
        label = "WxEnhLocalPlugins",
        depthOf = { if (it is WxEnhLocalPluginRoute.Home) 0 else 1 }
    ) { current ->
        when (current) {
            WxEnhLocalPluginRoute.Home -> {
                val scrollBehavior = MiuixScrollBehavior()
                PageScaffold(
                    title = provider.title(),
                    largeTitle = provider.title(),
                    scrollBehavior = scrollBehavior,
                    onBack = onBack
                ) { padding ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                        state = listState,
                        contentPadding = PaddingValues(
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp
                        )
                    ) {
                        item {
                            ScriptPluginSettingsMiuixContent.ScriptPluginSettingsContent(
                                context = context,
                                onOpenReadme = { readme = it },
                                onOpenMarket = {},
                                onOpenAgent = {},
                                onOpenManager = { route = WxEnhLocalPluginRoute.Manager },
                                onEditSource = { route = WxEnhLocalPluginRoute.Editor(it) }
                            )
                        }
                    }
                }
            }
            WxEnhLocalPluginRoute.Manager ->
                ScriptPluginSettingsMiuixContent.ScriptPluginManagerPage(context) {
                    route = WxEnhLocalPluginRoute.Home
                }
            is WxEnhLocalPluginRoute.Editor -> WxEnhLocalPluginEditor(context, current.plugin) {
                route = WxEnhLocalPluginRoute.Home
            }
        }
    }
    readme?.let { plugin ->
        ScriptPluginSettingsMiuixContent.ScriptPluginReadmeDialog(context, plugin) { readme = null }
    }
}

@Composable
private fun WxEnhLocalPluginEditor(
    context: Context,
    plugin: ScriptPluginRuntime.ScriptPlugin,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    var snapshot by remember(plugin.id) { mutableStateOf<WxEnhLocalPluginFiles.SourceSnapshot?>(null) }
    var text by remember(plugin.id) { mutableStateOf("") }
    var loading by remember(plugin.id) { mutableStateOf(true) }
    var saving by remember(plugin.id) { mutableStateOf(false) }
    var error by remember(plugin.id) { mutableStateOf("") }
    var confirmDiscard by remember(plugin.id) { mutableStateOf(false) }
    fun requestBack() {
        if (saving) return
        if (snapshot != null && text != snapshot?.text) confirmDiscard = true else onBack()
    }
    LaunchedEffect(plugin.id) {
        val result = withContext(Dispatchers.IO) { WxEnhLocalPluginFiles.readSource(context, plugin.id) }
        result.fold(
            onSuccess = { snapshot = it; text = it.text },
            onFailure = { error = it.message ?: "读取源码失败" }
        )
        loading = false
    }
    PageScaffold(
        title = "编辑本地插件",
        largeTitle = "编辑本地插件",
        scrollBehavior = scrollBehavior,
        onBack = ::requestBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = plugin.displayName ?: plugin.id) }
            item {
                SettingsCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("main.java · 保存前停止插件，保存后保持关闭", fontSize = 13.sp)
                        Text(
                            "编辑器只读写本地源码；新代码由你之后手动启用。文件在外部发生变化时会保留现有内容并提示重新打开。",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        if (loading) Text("正在读取源码…", modifier = Modifier.padding(top = 12.dp))
                        if (error.isNotBlank()) Text(error, modifier = Modifier.padding(top = 12.dp))
                        if (snapshot != null) {
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it },
                                enabled = !saving,
                                textStyle = TextStyle(
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace
                                ),
                                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                                    .heightIn(min = 320.dp, max = 620.dp)
                                    .background(MiuixTheme.colorScheme.secondaryVariant)
                                    .verticalScroll(rememberScrollState()).padding(10.dp)
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TextButton(
                                    text = "返回",
                                    onClick = ::requestBack,
                                    enabled = !saving,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.textButtonColorsPrimary()
                                )
                                TextButton(
                                    text = if (saving) "正在保存…" else "保存并关闭插件",
                                    enabled = !saving && text != snapshot?.text,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = {
                                        val original = snapshot ?: return@TextButton
                                        saving = true
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                WxEnhLocalPluginFiles.saveSource(context, original, text)
                                            }
                                            saving = false
                                            result.fold(
                                                onSuccess = {
                                                    snapshot = original.copy(text = text)
                                                    Toast.makeText(context, "源码已保存，插件保持关闭", Toast.LENGTH_SHORT).show()
                                                    onBack()
                                                },
                                                onFailure = { error = it.message ?: "保存源码失败" }
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmDiscard) WindowDialog(
        show = true,
        title = "放弃未保存修改？",
        onDismissRequest = { confirmDiscard = false },
        content = {
            Column {
                Text("当前文件保持原样。")
                TextButton(
                    text = "继续编辑",
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
                TextButton(
                    text = "放弃修改并返回",
                    onClick = { confirmDiscard = false; onBack() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    )
}
