package com.kwentako.app.util

import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Source of "now" so business logic is testable and time-zone handling lives in one place. */
interface AppClock {
    fun today(): LocalDate
    fun nowMillis(): Long
}

class SystemAppClock @Inject constructor() : AppClock {
    override fun today(): LocalDate = LocalDate.now(ZoneId.systemDefault())
    override fun nowMillis(): Long = System.currentTimeMillis()
}
