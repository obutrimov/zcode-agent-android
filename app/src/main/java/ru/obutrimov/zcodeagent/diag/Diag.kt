package ru.obutrimov.zcodeagent.diag

import android.util.Log

/** Маскирование sid по длине: короткие значения не раскрываются даже частично. */
fun maskSid(sid: String?): String = when {
    sid.isNullOrEmpty() -> "—"
    sid.length <= 4 -> "…"
    sid.length <= 8 -> "${sid.first()}…${sid.last()}"
    else -> "${sid.take(4)}…${sid.takeLast(4)}"
}

object Diag {

    const val TAG = "ZcodeDiag"

    /** Белый список полей по событиям диагностики; прочие поля в logcat не попадают. */
    val allowedFields: Map<String, Set<String>> = mapOf(
        "webview_created" to setOf("sdkInt"),
        "load_started" to setOf("host"),
        "load_finished" to setOf("host"),
        "main_frame_error" to setOf("kind", "httpStatus", "errorCode"),
        "ssl_error" to setOf("errorCode"),
        "renderer_gone" to setOf("didCrash", "count"),
        "renderer_crash_exhausted" to setOf("count"),
        "nav_internal" to setOf("host"),
        "nav_external" to setOf("host"),
        "nav_blocked" to setOf("reason"),
        "scheme_system" to setOf("scheme", "ok"),
        "popup_window" to setOf("host"),
        "oauth_window" to setOf("host"),
        "oauth_start" to setOf("host"),
        "oauth_complete" to setOf("host"),
        "oauth_closed" to setOf("reason"),
        "oauth_blocked" to setOf("reason"),
        "service_start" to setOf("fgsType", "sdkInt"),
        "service_stop" to setOf("reason"),
        "notification_permission" to setOf("granted"),
        "battery_opt_requested" to setOf("shown"),
        "webview_visibility" to setOf(
            "stage",
            "shown",
            "windowVis",
            "viewVis",
            "attached",
            "resumed",
        ),
        "shim_injected" to setOf("stage"),
        "bridge_attached" to setOf("ok"),
        "bridge_dropped" to setOf("reason"),
        "settings_save" to setOf("ok"),
        "bridge_counter" to setOf("name"),
        "ws_state" to setOf("state"),
        "notify_in" to setOf("kind", "open"),
        "notify_shown" to setOf("kind"),
        "notify_dropped" to setOf("reason"),
        "notify_open" to setOf("pending", "dropped"),
        "notify_cleared" to setOf("n"),
        "notify_merged" to setOf("n"),
        "app_launch" to setOf("kind"),
        "service_restart" to setOf("attempt", "decision"),
        "restore_done" to setOf("attempt"),
        "restore_failed" to setOf("reason"),
        "page_takeover" to setOf("attempt"),
        "wake_lock" to setOf("on"),
        "prev_exit" to setOf("kind"),
        "link_adopted" to setOf("changed"),
        "webview_visibility_kept" to emptySet(),
        "favorite_changed" to setOf("on"),
        "favorite_save" to setOf("ok"),
        "chat_switch" to setOf("kind"),
        "chat_renamed" to setOf("ok"),
        "session_stats" to setOf("active", "attention"),
        "sound_applied" to setOf("changed"),
        "splash_shown" to emptySet(),
        "wake_retake" to emptySet(),
        "link_state" to setOf("on", "state"),
        "link_alert" to setOf("on", "kept"),
        "link_restored" to emptySet(),
        "notice_restored" to emptySet(),
        "camera_permission" to setOf("granted"),
        "qr_scan" to setOf("result"),
        "page_failure" to setOf("reason"),
        "file_chooser" to setOf("result", "count"),
        "auto_approve" to setOf("kind", "elsewhere"),
        "auto_approve_switch" to setOf("on"),
        "artifact_opened" to setOf("kind"),
        "artifact_open_failed" to setOf("reason"),
    )

    /** Значение поля в одну строку logcat: управляющие символы заменены пробелом, длина не больше 64 символов. */
    fun renderValue(value: Any?): String =
        value.toString().take(MAX_VALUE_LENGTH).map { if (it.isISOControl()) ' ' else it }.joinToString("")

    /** Одна строка в logcat: имя события и только разрешённые для него поля. */
    fun event(name: String, fields: Map<String, Any?>) {
        val allowed = allowedFields[name].orEmpty()
        val rendered = fields.entries
            .filter { it.key in allowed }
            .joinToString(separator = " ") { "${it.key}=${renderValue(it.value)}" }
        Log.i(TAG, if (rendered.isEmpty()) name else "$name $rendered")
    }

    private const val MAX_VALUE_LENGTH = 64
}
