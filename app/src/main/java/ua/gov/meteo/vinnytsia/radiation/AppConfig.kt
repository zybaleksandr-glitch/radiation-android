package ua.gov.meteo.vinnytsia.radiation

import android.content.Context

class AppConfig(context: Context) {
    private val prefs = context.getSharedPreferences("radiation_config", Context.MODE_PRIVATE)

    companion object {
        val OPERATORS = listOf(
            "Собчук В.М.",
            "Гудима С.І.",
            "Загородня В.П.",
            "Зуб О.А.",
            "Сич Н.Г."
        )

        const val FILE_PREFIX = "Інформація щодо радіаційного контролю АМС Вінниця "
        const val MAIL_TO = "rchwatch@gmail.com"
        const val MAIL_SUBJECT = "Вінниця Моніторинг радіаційної та хімічної обстановки"
        const val WINTER_MODE_START = "2026-10-25 04:00"
        const val SUMMER_MODE_START = "2027-03-28 03:00"
        const val WINTER_SHIFT_HOURS = -1
    }

    var lastOperator: String
        get() = prefs.getString("last_operator", OPERATORS[0]) ?: OPERATORS[0]
        set(value) = prefs.edit().putString("last_operator", value).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var lastRemindedSlotKey: String?
        get() = prefs.getString("last_reminded_slot", null)
        set(value) = prefs.edit().putString("last_reminded_slot", value).apply()
}
