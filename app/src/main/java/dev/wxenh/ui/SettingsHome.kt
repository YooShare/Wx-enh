package dev.wxenh.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wxenh.product.FeatureCatalog
import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.miuix.FeatureGroupEntry
import h.Hchat.ui.miuix.NavIcons
import h.Hchat.ui.miuix.PageScaffold
import h.Hchat.ui.miuix.SettingsCard
import h.Hchat.ui.miuix.SettingsSearchEntry
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class HomeGroupSpec(
    val key: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val featureIds: List<String>
)

private val homeGroupSpecs = listOf(
    HomeGroupSpec(
        key = "chat",
        title = "聊天与消息",
        summary = "防撤回、点歌、定时任务、手势与输入提示",
        icon = NavIcons.Quote,
        featureIds = listOf(
            FeatureCatalog.ANTI_RECALL,
            FeatureCatalog.MUSIC,
            FeatureCatalog.SCHEDULE,
            FeatureCatalog.GESTURES,
            FeatureCatalog.INPUT_HINT
        )
    ),
    HomeGroupSpec(
        key = "moments",
        title = "朋友圈",
        summary = "朋友圈防撤回与广告过滤",
        icon = NavIcons.Practical,
        featureIds = listOf(FeatureCatalog.SNS_ANTI_RECALL, FeatureCatalog.MOMENTS_ADS)
    ),
    HomeGroupSpec(
        key = "tools",
        title = "工具与扩展",
        summary = "快捷结束、扫码相机与本地插件",
        icon = NavIcons.Modules,
        featureIds = listOf(
            FeatureCatalog.TERMINATE,
            FeatureCatalog.SCAN_CAMERA,
            FeatureCatalog.LOCAL_PLUGINS
        )
    )
)

/** The home page and search share the product's stable feature order and original providers. */
internal fun wxEnhFeatureGroups(providers: List<FeatureSettingsProvider>): List<FeatureGroupEntry> {
    val providersById = providers.associateBy { it.featureId() }
    return homeGroupSpecs.map { spec ->
        FeatureGroupEntry(
            title = spec.title,
            providers = spec.featureIds.mapNotNull { providersById[it] }
        )
    }.filter { it.providers.isNotEmpty() }
}

@Composable
internal fun WxEnhSettingsHome(
    providers: List<FeatureSettingsProvider>,
    listState: LazyListState,
    onOpenSearch: () -> Unit,
    onOpenGroup: (FeatureGroupEntry) -> Unit
) {
    val groups = remember(providers) { wxEnhFeatureGroups(providers) }
    val specsByTitle = remember { homeGroupSpecs.associateBy { it.title } }
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = "Wx-enh",
        largeTitle = "Wx-enh",
        scrollBehavior = scrollBehavior
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item(key = "wxenh:search", contentType = "search") {
                SettingsSearchEntry(onClick = onOpenSearch)
            }
            items(
                items = groups,
                key = { "wxenh:group:${specsByTitle.getValue(it.title).key}" },
                contentType = { "feature-group" }
            ) { group ->
                SettingsCard {
                    HomeGroupRow(
                        group = group,
                        spec = specsByTitle.getValue(group.title),
                        onClick = { onOpenGroup(group) }
                    )
                }
            }
            if (groups.isEmpty()) {
                item(key = "wxenh:empty", contentType = "empty") {
                    Text(
                        text = "功能正在初始化，请稍后重新进入",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeGroupRow(group: FeatureGroupEntry, spec: HomeGroupSpec, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 100.dp)
            .semantics(mergeDescendants = true) {}
            .clickable(role = Role.Button, onClickLabel = "打开${group.title}", onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier.size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                imageVector = spec.icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.primary),
                modifier = Modifier.size(23.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = group.title,
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = spec.summary,
                color = colors.onSurfaceVariantSummary,
                fontSize = 13.sp
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${group.providers.size} 项",
                color = colors.onSurfaceVariantSummary,
                fontSize = 12.sp
            )
            Text(
                text = "单击",
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .background(colors.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
                    .clearAndSetSemantics {}
            )
        }
    }
}
