package com.glacialhex.hearth.model

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * One door opening or closing, stamped with the phone's clock when the board reported
 * it (the course spec asks the app, not the board, to keep this log).
 */
@Entity(tableName = "door_events")
data class DoorEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Milliseconds since the epoch. */
    val time: Long,
    val isOpen: Boolean,
    /** True for events that came from the built-in demo board. */
    val isDemo: Boolean = false,
)

@Dao
interface DoorEventDao {
    /** Newest first. The id breaks ties between events in the same millisecond. */
    @Query("SELECT * FROM door_events ORDER BY time DESC, id DESC")
    fun observeAll(): Flow<List<DoorEvent>>

    @Insert
    suspend fun insert(event: DoorEvent)

    @Query("DELETE FROM door_events WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM door_events WHERE isDemo = 1")
    suspend fun deleteDemo()

    @Query("DELETE FROM door_events")
    suspend fun deleteAll()
}

@Database(entities = [DoorEvent::class], version = 1)
abstract class DoorDatabase : RoomDatabase() {
    abstract fun doorEvents(): DoorEventDao

    companion object {
        fun open(context: Context): DoorDatabase =
            Room.databaseBuilder(context, DoorDatabase::class.java, "door-log.db").build()
    }
}
