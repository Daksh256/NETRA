package com.example.netra.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.netra.data.local.dao.ChatMessageDao
import com.example.netra.data.local.dao.PeerLocationDao
import com.example.netra.data.local.dao.TriageReportDao
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.data.local.entity.PeerLocation
import com.example.netra.data.local.entity.TriageReport

@Database(
    entities = [ChatMessage::class, PeerLocation::class, TriageReport::class],
    version = 4,
    exportSchema = false
)
abstract class NetraDatabase : RoomDatabase() {

    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun peerLocationDao(): PeerLocationDao
    abstract fun triageReportDao(): TriageReportDao

    companion object {
        @Volatile
        private var INSTANCE: NetraDatabase? = null

        fun getInstance(context: Context): NetraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NetraDatabase::class.java,
                    "netra_database"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

