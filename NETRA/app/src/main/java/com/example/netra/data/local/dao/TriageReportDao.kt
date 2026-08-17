package com.example.netra.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.netra.data.local.entity.TriageReport
import kotlinx.coroutines.flow.Flow

@Dao
interface TriageReportDao {

    @Query("SELECT * FROM triage_reports ORDER BY createdAt DESC")
    fun getAll(): Flow<List<TriageReport>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: TriageReport)

    @Query("UPDATE triage_reports SET smsSent = 1 WHERE id = :id")
    suspend fun markSmsSent(id: String)
}
