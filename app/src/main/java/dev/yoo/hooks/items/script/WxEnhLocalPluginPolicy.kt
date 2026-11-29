package dev.yoo.hooks.items.script

/** Fixed build capability boundary; independent of imported preferences or hidden routes. */
object WxEnhLocalPluginPolicy {
    const val LOCAL_PLUGINS_ENABLED = true
    const val AGENT_ENABLED = false
    const val ONLINE_PLUGINS_ENABLED = false
    const val MODULE_UPDATES_ENABLED = false

    @JvmStatic
    fun requireAgent() {
        check(AGENT_ENABLED) { "Wx-enh 构建已移除插件 Agent 与其联网/终端能力" }
    }

    @JvmStatic
    fun requireOnlinePlugins() {
        check(ONLINE_PLUGINS_ENABLED) { "Wx-enh 构建仅提供本地插件，在线插件能力已关闭" }
    }

    @JvmStatic
    fun requireModuleUpdates() {
        check(MODULE_UPDATES_ENABLED) { "Wx-enh 构建使用本地安装包更新，在线模块更新已关闭" }
    }
}
