package com.hypewake.app.ui

/** Formats stored 24-hour values for people; alarm scheduling continues to use 0..23. */
fun formatAlarmTime(hour24: Int, minute: Int): String {
    require(hour24 in 0..23 && minute in 0..59)
    val hour12 = when (val remainder = hour24 % 12) {
        0 -> 12
        else -> remainder
    }
    return "%d:%02d %s".format(hour12, minute, if (hour24 < 12) "AM" else "PM")
}
