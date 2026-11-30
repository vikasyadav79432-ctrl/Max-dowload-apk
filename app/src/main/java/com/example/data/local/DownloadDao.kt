package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAtMillis DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING', 'PAUSED') ORDER BY createdAtMillis DESC")
    fun observeActiveDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED') ORDER BY COALESCE(completedAtMillis, createdAtMillis) DESC")
    fun observeHistoryDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING') AND downloadManagerId IS NOT NULL")
    suspend fun getActiveDownloadManagerRecords(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED'")
    suspend fun getCompletedDownloads(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query("UPDATE downloads SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, status = :status WHERE id = :id")
    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        status: String
    )

    @Query("UPDATE downloads SET status = :status, errorMessage = :errorMessage, completedAtMillis = :completedAtMillis WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: String,
        errorMessage: String? = null,
        completedAtMillis: Long? = null
    )

    @Query("UPDATE downloads SET status = 'COMPLETED', localUri = :localUri, downloadedBytes = :finalBytes, totalBytes = :finalBytes, stagingPath = NULL, errorMessage = NULL, completedAtMillis = :completedAtMillis WHERE id = :id")
    suspend fun markCompleted(
        id: Long,
        localUri: String,
        finalBytes: Long,
        completedAtMillis: Long
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearHistory()
}
