package it.bitprepared.prbm.mobile.activity

import android.content.Context
import android.net.Uri
import android.util.Log
import it.bitprepared.prbm.mobile.BuildConfig
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local, shareable diagnostics for attachment persistence and loading. URI values are never logged. */
object AttachmentDiagnostics {
  private const val TAG = "AttachmentDiagnostics"
  private const val LOG_FILE = "attachment_diagnostics.log"

  @Synchronized
  fun record(context: Context, stage: String, uriStrings: List<String>) {
    val states = uriStrings.mapNotNull { rawUri ->
      runCatching { inspect(context, Uri.parse(rawUri)) }.getOrNull()
    }
    val schemeCounts = states.groupingBy { it.scheme }.eachCount().toSortedMap()
    val line = buildString {
      append(SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date()))
      append(" app_version=").append(BuildConfig.VERSION_NAME)
      append(" version_code=").append(BuildConfig.VERSION_CODE)
      append(" stage=").append(stage)
      append(" uri_count=").append(uriStrings.size)
      append(" inspected=").append(states.size)
      append(" schemes=").append(schemeCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" })
      append(" readable=").append(states.count { it.readable })
      append(" persisted_read_grants=").append(states.count { it.persistedReadGrant })
    }
    Log.i(TAG, line)
    appendLine(context, line)
  }

  fun logFile(context: Context): File = File(context.filesDir, LOG_FILE).apply {
    parentFile?.mkdirs()
    if (!exists()) createNewFile()
  }

  fun uploadToCrashlytics(context: Context) {
    val lines = logFile(context).takeIf { it.isFile }?.readLines().orEmpty().takeLast(120)
    val crashlytics = FirebaseCrashlytics.getInstance()
    crashlytics.setCustomKey("attachment_diagnostic_record_count", lines.size)
    lines.forEach { crashlytics.log("attachment_diagnostic $it") }
    crashlytics.recordException(
      AttachmentDiagnosticsSharedException("User requested attachment diagnostics (${lines.size} records)")
    )
  }

  @Synchronized
  fun recordGlideFailure(context: Context, uriString: String, errorType: String) {
    val state = runCatching { inspect(context, Uri.parse(uriString)) }.getOrNull()
    val line = buildString {
      append(SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date()))
      append(" app_version=").append(BuildConfig.VERSION_NAME)
      append(" version_code=").append(BuildConfig.VERSION_CODE)
      append(" stage=glide_load_failed")
      append(" uri_count=1")
      append(" scheme=").append(state?.scheme ?: "unknown")
      append(" readable=").append(state?.readable ?: false)
      append(" persisted_read_grant=").append(state?.persistedReadGrant ?: false)
      append(" error_type=").append(errorType.substringAfterLast('.'))
    }
    Log.w(TAG, line)
    appendLine(context, line)
  }

  private fun appendLine(context: Context, line: String) {
    runCatching {
      val file = logFile(context)
      if (file.length() > 256 * 1024) file.writeText("")
      file.appendText("$line\n")
    }.onFailure { Log.w(TAG, "Could not append attachment diagnostics", it) }
  }

  private fun inspect(context: Context, uri: Uri): UriState {
    val scheme = uri.scheme ?: "unknown"
    val readable = runCatching {
      context.contentResolver.openInputStream(uri)?.use { it.read() >= 0 } ?: false
    }.getOrDefault(false)
    val persistedReadGrant = scheme == "content" && runCatching {
      context.contentResolver.persistedUriPermissions.any {
        it.uri == uri && it.isReadPermission
      }
    }.getOrDefault(false)
    return UriState(scheme, readable, persistedReadGrant)
  }

  private data class UriState(
    val scheme: String,
    val readable: Boolean,
    val persistedReadGrant: Boolean,
  )

  private class AttachmentDiagnosticsSharedException(message: String) : Exception(message)
}
