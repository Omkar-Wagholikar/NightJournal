package com.example.nightjournal.data

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface BenchmarkDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(run: BenchmarkRun): Long

    @Query("SELECT * FROM benchmark_runs ORDER BY timestamp DESC")
    fun getAllRuns(): LiveData<List<BenchmarkRun>>

    @Query("SELECT COUNT(*) FROM benchmark_runs")
    fun getRunCount(): LiveData<Int>

    @Query("SELECT * FROM benchmark_runs ORDER BY timestamp DESC")
    suspend fun getAllRunsOnce(): List<BenchmarkRun>
}
