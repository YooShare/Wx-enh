package dev.yoo.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.hooks.items.script.ScriptPluginManager
import dev.yoo.hooks.items.script.ScriptPluginRuntime
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.miuix.FeatureGroupEntry
import dev.yoo.ui.miuix.InsetDivider
import dev.yoo.ui.miuix.PageScaffold
import dev.yoo.ui.miuix.SettingsCard
import dev.yoo.ui.miuix.featureSubSearchTerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Retained for legacy search callers; the actual home lists each feature directly. */
internal fun yooFeatureGroups(providers: List<FeatureSettingsProvider>): List<FeatureGroupEntry> =
    HomeFeatureIndex.sections(providers).map { FeatureGroupEntry(it.title, it.providers) }

@Composable
internal fun YooSettingsHome(
    context: Context,
    providers: List<FeatureSettingsProvider>,
    listState: LazyListState,
    onOpenProvider: (FeatureSettingsProvider) -> Unit,
    onOpenPluginManager: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val keyword = query.trim()
    val searching = keyword.isNotEmpty()
    val sections = remember(providers, query) {
        HomeFeatureIndex.sections(providers, query, ::featureSubSearchTerms)
    }
    val searchListState = rememberLazyListState()
    val appContext = context.applicationContext ?: context
    var plugins by remember(appContext) { mutableStateOf<List<ScriptPluginRuntime.ScriptPlugin>>(emptyList()) }
    var catalogVersion by remember { mutableIntStateOf(0) }
    val updateScope = rememberCoroutineScope()
    DisposableEffect(appContext, searching) {
        val subscription = if (searching) ScriptPluginRuntime.subscribePluginCatalog(appContext) {
            updateScope.launch { catalogVersion++ }
        } else null
        onDispose { subscription?.unsubscribe() }
    }
    LaunchedEffect(appContext, searching, catalogVersion) {
        if (searching) plugins = withContext(Dispatchers.IO) {
            runCatching { ScriptPluginManager.listForDisplay(appContext).map { it.plugin } }
                .onFailure { dev.yoo.utils.HLog.e("[Yoo:Search] 插件目录读取失败", it) }
                .getOrDefault(emptyList())
        }
    }
    val pluginMatches = remember(keyword, plugins) {
        if (!searching) emptyList() else plugins.filter {
            sequenceOf(it.id, it.name, it.displayName.orEmpty(), it.dir.name, it.author, it.version)
                .any { value -> value.contains(keyword, true) }
        }
    }
    LaunchedEffect(query) { if (searching) searchListState.scrollToItem(0) }
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(title = "Wx-enh", largeTitle = "Wx-enh", scrollBehavior = scrollBehavior) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = if (searching) searchListState else listState,
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 2.dp,
                bottom = padding.calculateBottomPadding() + 20.dp)
        ) {
            item(key = "wxenh:search", contentType = "search") {
                InlineHomeSearch(query) { query = it }
            }
            item(key = "wxenh:account", contentType = "account") {
                HostInfoCard(context)
                Spacer(Modifier.height(10.dp))
            }
            sections.forEach { section ->
                item(key = "wxenh:section:${section.key}", contentType = "feature-section") {
                    Text(section.title, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 7.dp))
                    SettingsCard {
                        section.providers.forEachIndexed { index, provider ->
                            key(provider.featureId()) {
                                FeatureControlRow(context, provider) { onOpenProvider(provider) }
                            }
                            if (index < section.providers.lastIndex) InsetDivider(18.dp)
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                }
            }
            if (pluginMatches.isNotEmpty()) {
                item(key = "wxenh:plugins", contentType = "plugin-matches") {
                    Text("本地插件", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                    SettingsCard {
                        pluginMatches.forEachIndexed { index, plugin ->
                            Row(Modifier.fillMaxWidth().settingsClick(onClick = onOpenPluginManager)
                                .padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(plugin.displayName ?: plugin.name.ifBlank { plugin.id },
                                    modifier = Modifier.weight(1f, fill = false), color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp)
                                InteractionHint("管理")
                            }
                            if (index < pluginMatches.lastIndex) InsetDivider(18.dp)
                        }
                    }
                }
            }
            if (sections.isEmpty() && pluginMatches.isEmpty()) {
                item(key = "wxenh:empty", contentType = "empty") {
                    Text(if (searching) "没有匹配的功能或插件" else "功能正在初始化，请稍后重新进入",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp))
                }
            }
        }
    }
}

/** A meaningful search affordance, drawn locally without an icon font or image resource. */
@Composable
internal fun HomeSearchIcon() {
    val color = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Canvas(Modifier.size(19.dp).clearAndSetSemantics { contentDescription = "搜索" }) {
        val stroke = 1.7.dp.toPx()
        drawCircle(color, radius = size.minDimension * 0.30f,
            center = Offset(size.width * 0.40f, size.height * 0.40f), style = Stroke(stroke))
        drawLine(color, Offset(size.width * 0.63f, size.height * 0.63f),
            Offset(size.width * 0.91f, size.height * 0.91f), strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/** Editable on the current page: focusing this field never changes the navigation stack. */
@Composable
private fun InlineHomeSearch(query: String, onQueryChange: (String) -> Unit) {
    HomeSearchField(query, onQueryChange, placeholder = "搜索功能、分类或描述")
}

/** Shared visual and interaction contract for home-style search fields. */
@Composable
internal fun HomeSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        .clip(RoundedCornerShape(18.dp)).background(MiuixTheme.colorScheme.secondaryVariant)
        .heightIn(min = 46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeSearchIcon()
        Spacer(Modifier.width(10.dp))
        BasicTextField(value = query, onValueChange = onQueryChange, singleLine = true,
            modifier = Modifier.weight(1f).then(fieldModifier).padding(vertical = 13.dp),
            textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            decorationBox = { input ->
                Box {
                    if (query.isEmpty()) Text(placeholder, fontSize = 15.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    input()
                }
            })
        if (query.isNotEmpty()) Text("清除", fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.settingsClick(onClick = { onQueryChange("") })
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
    }
}
