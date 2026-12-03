package com.gero.personal.data

import android.content.Context
import androidx.room.Room

internal object GeroStorage {
    @Volatile private var instance: GeroDatabase? = null

    fun database(context: Context): GeroDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GeroDatabase::class.java, "gero.db")
                .build().also { instance = it }
        }
}
