package com.example.netra.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.netra.data.local.dao.BulletinPostDao
import com.example.netra.data.local.dao.ChatMessageDao
import com.example.netra.data.local.dao.PeerLocationDao
import com.example.netra.data.local.entity.BulletinPost
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.data.local.entity.PeerLocation

@Database(
    entities = [ChatMessage::class, BulletinPost::class, PeerLocation::class],
    version = 1,
    exportSchema = false
)
abstract class NetraDatabase : RoomDatabase() {

    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun bulletinPostDao(): BulletinPostDao
    abstract fun peerLocationDao(): PeerLocationDao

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
