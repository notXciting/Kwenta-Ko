package com.kwentako.app.data.local.db

import androidx.room.TypeConverter
import java.time.LocalDate

/** Dates are stored as epoch days so SQL range queries and sorting work on plain integers. */
class Converters {
    @TypeConverter fun fromLocalDate(date: LocalDate?): Long? = date?.toEpochDay()
    @TypeConverter fun toLocalDate(epochDay: Long?): LocalDate? = epochDay?.let(LocalDate::ofEpochDay)
}
