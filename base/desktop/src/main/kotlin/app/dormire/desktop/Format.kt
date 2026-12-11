package app.dormire.desktop

/** 215000 ms as "3:35". */
fun clock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
