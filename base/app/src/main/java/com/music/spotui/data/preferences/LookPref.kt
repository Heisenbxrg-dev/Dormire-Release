package com.music.spotui.data.preferences

/**
 * The app has a single look, Classic. The type stays so that the code asking "which look" (the accent
 * of a look, the Android 12 colours) keeps reading [Look.CLASSIC]; there is nothing to choose.
 */
enum class Look { CLASSIC }

object LookPref {
    val look: Look get() = Look.CLASSIC
}
