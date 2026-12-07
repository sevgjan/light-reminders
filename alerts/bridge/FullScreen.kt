package PACKAGE

import io.github.sevgjan.alerts.FullScreenAlerts

/** Sideload build: replaces the tool's no-op FullScreen stub (PACKAGE becomes the stub's package). */
internal object FullScreen {
    const val available = true

    fun show(id: String, title: String, big: String, text: String, actions: List<String>, job: String?): Boolean =
        FullScreenAlerts.show(id, title, big, text, actions.toTypedArray(), job)

    fun schedule(
        group: String,
        ids: List<String>,
        times: List<Long>,
        titles: List<String>,
        bigs: List<String>,
        texts: List<String>,
        actions: List<String>,
        job: String?,
    ): Boolean = FullScreenAlerts.schedule(group, ids, times, titles, bigs, texts, actions, job)
}
