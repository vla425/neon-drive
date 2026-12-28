package com.neondrive.player

import android.content.Context

object SpeedLimitProvider {
    fun current(context: Context): Int? {
        val v = context.getSharedPreferences("neon", Context.MODE_PRIVATE)
            .getInt("speed_limit", 0)
        return if (v in 5..180) v else null
    }

    fun set(context: Context, value: Int?) {
        context.getSharedPreferences("neon", Context.MODE_PRIVATE)
            .edit().putInt("speed_limit", value ?: 0).apply()
    }
}
