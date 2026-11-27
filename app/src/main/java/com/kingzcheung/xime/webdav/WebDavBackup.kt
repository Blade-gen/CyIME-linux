package com.kingzcheung.xime.webdav

import android.content.Context
import com.kingzcheung.xime.settings.BackupManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** WebDAV 上的备份：上传「导出备份」同一个包，列出、下载恢复、删除。都在后台线程调。 */
object WebDavBackup {
    const val DIR = "backups/"
    private const val PREFIX = "CyIME备份-"

    data class Entry(val name: String, val size: Long, val modifiedAt: Long)

    fun fileName(now: Date = Date()): String =
        PREFIX + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(now) + ".zip"

    /** 上传一份新备份，返回文件名。 */
    fun upload(context: Context, includePersonal: Boolean, includeClipboardHistory: Boolean): String {
        val bytes = BackupManager.archiveBytes(context, includePersonal, includeClipboardHistory)
        val name = fileName()
        val response = WebDavClient(WebDav.config(context)).put(DIR + name, bytes, "application/zip")
        if (!response.ok) throw DavException(davStatusMessage(response.status), response.status)
        return name
    }

    /** 远端的备份，新的在前。 */
    fun list(context: Context): List<Entry> = WebDavClient(WebDav.config(context)).list(DIR)
        .filter { it.name.endsWith(".zip", ignoreCase = true) }
        .map { Entry(it.name, it.size, it.modifiedAt) }
        .sortedWith(compareByDescending<Entry> { it.modifiedAt }.thenByDescending { it.name })

    /** 下载一份备份，校验是 CyIME 备份后交给 [BackupManager.importBackup]。 */
    fun download(context: Context, name: String): ByteArray {
        val config = WebDav.config(context)
        val response = WebDavClient(config).request("GET", config.resolve(DIR + name))
        if (!response.ok) throw DavException(davStatusMessage(response.status), response.status)
        return BackupManager.checkDownloadedBackup(response.body)
    }

    fun delete(context: Context, name: String) {
        val config = WebDav.config(context)
        val status = WebDavClient(config).request("DELETE", config.resolve(DIR + name)).status
        if (status !in 200..299 && status != 404) throw DavException(davStatusMessage(status), status)
    }
}
