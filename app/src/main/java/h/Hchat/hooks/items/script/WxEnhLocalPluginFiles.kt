package h.Hchat.hooks.items.script

import android.content.Context
import android.system.Os
import h.Hchat.preferences.HchatStorage
import h.Hchat.utils.HLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

/** User-driven local source editing. Reading and saving never evaluate script text. */
object WxEnhLocalPluginFiles {
    const val MAX_EDITOR_BYTES = 2 * 1024 * 1024

    data class SourceSnapshot(
        val pluginId: String,
        val canonicalPath: String,
        val sha256: String,
        val text: String
    )

    fun readSource(context: Context, pluginId: String): Result<SourceSnapshot> = runCatching {
        ScriptPluginTransactionCoordinator.withPluginLocks(context, listOf(pluginId)) {
            val source = sourceFile(context, pluginId)
            val bytes = readBounded(source)
            val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            SourceSnapshot(pluginId, source.canonicalPath, digest(bytes), text)
        }
    }.onFailure { HLog.e("[Wx-enh:LocalPlugins] 读取本地插件源码失败", it) }

    fun saveSource(context: Context, snapshot: SourceSnapshot, text: String): Result<Unit> = runCatching {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_EDITOR_BYTES) { "内置编辑器限 2 MiB，请用本地文件编辑器处理较大的源码" }
        ScriptPluginTransactionCoordinator.withPluginLocks(context, listOf(snapshot.pluginId)) {
            val source = sourceFile(context, snapshot.pluginId)
            check(source.canonicalPath == snapshot.canonicalPath) { "插件路径已变更，请重新打开编辑器" }
            check(digest(readBounded(source)) == snapshot.sha256) { "源码已被其它操作修改，请重新打开后编辑" }
            // A save must never execute newly edited code. Disable first and keep disabled;
            // the user may explicitly enable it after reviewing the new file.
            ScriptPluginRuntime.setPluginEnabled(context, snapshot.pluginId, false).getOrThrow()
            check(digest(readBounded(source)) == snapshot.sha256) { "停止插件时源码发生变化，已保留当前文件" }
            val temporary = File(source.parentFile, ".wxenh-source-${UUID.randomUUID()}.tmp")
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(bytes)
                    output.fd.sync()
                }
                check(sourceFile(context, snapshot.pluginId).canonicalPath == snapshot.canonicalPath)
                check(digest(readBounded(source)) == snapshot.sha256) { "保存前源码发生变化，已保留当前文件" }
                Os.rename(temporary.absolutePath, source.absolutePath)
            } finally {
                if (temporary.exists() && !temporary.delete()) {
                    HLog.e("[Wx-enh:LocalPlugins] 清理源码保存暂存文件失败")
                }
            }
            ScriptPluginRuntime.refreshPluginObserver(context, snapshot.pluginId)
        }
    }.onFailure { HLog.e("[Wx-enh:LocalPlugins] 保存本地插件源码失败", it) }

    fun reloadEnabledPlugin(context: Context, pluginId: String): Result<Unit> = runCatching {
        val prefs = HchatStorage.preferences(context, ScriptPluginSettings.PREFS_NAME)
        check(prefs.getBoolean(ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE)) {
            "请先开启插件总开关"
        }
        check(ScriptPluginRuntime.isPluginEnabled(context, pluginId)) { "请先开启此插件" }
        ScriptPluginRuntime.reloadPlugin(context, pluginId).getOrThrow()
    }.onFailure { HLog.e("[Wx-enh:LocalPlugins] 手动重载插件失败", it) }

    private fun sourceFile(context: Context, pluginId: String): File {
        require(pluginId.isNotBlank() && pluginId.length <= 128 &&
            pluginId != "." && pluginId != ".." &&
            !pluginId.contains('/') && !pluginId.contains('\\') && !pluginId.contains('\u0000')) {
            "插件 ID 无效"
        }
        val root = ScriptPluginRuntime.scriptDir(context).canonicalFile
        val rawDirectory = File(root, pluginId)
        require(!Files.isSymbolicLink(rawDirectory.toPath())) { "插件目录是符号链接" }
        val directory = rawDirectory.canonicalFile
        require(directory.parentFile == root && directory.isDirectory) { "插件目录已变更" }
        val source = File(directory, "main.java")
        require(!Files.isSymbolicLink(source.toPath())) { "插件主文件是符号链接" }
        require(source.canonicalFile.parentFile == directory && source.isFile) { "插件主文件缺失" }
        return source
    }

    private fun readBounded(file: File): ByteArray {
        require(file.length() <= MAX_EDITOR_BYTES) { "内置编辑器限 2 MiB，请用本地文件编辑器处理较大的源码" }
        return file.inputStream().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer, 0, minOf(buffer.size, MAX_EDITOR_BYTES - total + 1))
                if (count < 0) break
                total += count
                require(total <= MAX_EDITOR_BYTES) { "源码超过内置编辑器上限" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
