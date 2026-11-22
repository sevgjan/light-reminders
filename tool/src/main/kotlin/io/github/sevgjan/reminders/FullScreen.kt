package io.github.sevgjan.reminders

/**
 * Full-screen alerts hook. This stub does nothing, so on Light's builder the caller posts a plain SDK
 * notification. Sideload builds (ALERTS=1 tools/dev.sh) swap in a version that calls the
 * sideload-only alerts module (tools/alerts), which wakes the screen with a full-screen alert.
 *
 * Buttons: SNOOZE (15, 30 or 60 minutes) and CLOSE are handled by the module; any other label comes back to [job] as
 * input `alert_action` = "LABEL:id".
 */
@Suppress("UNUSED_PARAMETER")
internal object FullScreen {
    /** True in sideload builds, where notification permissions are granted with adb, so LightOS isn't asked. */
    const val available = false

    fun show(id: String, title: String, big: String, text: String, actions: List<String>, job: String?): Boolean = false

    /** Exact alarms for alerts known ahead (sideload only); false here, so the tool keeps its background job. */
    fun schedule(
        group: String,
        ids: List<String>,
        times: List<Long>,
        titles: List<String>,
        bigs: List<String>,
        texts: List<String>,
        actions: List<String>,
        job: String?,
    ): Boolean = false
}
