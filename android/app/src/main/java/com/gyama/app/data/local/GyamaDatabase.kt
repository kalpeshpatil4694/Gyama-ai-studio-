package com.gyama.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.data.local.dao.DeliverableDao
import com.gyama.app.data.local.dao.NotificationDao
import com.gyama.app.data.local.dao.ProjectDao
import com.gyama.app.data.local.dao.TaskDao
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity

class GyamaConverters {
    @TypeConverter fun fromProjectStatus(value: ProjectStatus): String = value.name
    @TypeConverter fun toProjectStatus(value: String): ProjectStatus = ProjectStatus.valueOf(value)

    @TypeConverter fun fromTaskStatus(value: TaskStatus): String = value.name
    @TypeConverter fun toTaskStatus(value: String): TaskStatus = TaskStatus.valueOf(value)

    @TypeConverter fun fromProjectPriority(value: ProjectPriority): String = value.name
    @TypeConverter fun toProjectPriority(value: String): ProjectPriority = ProjectPriority.valueOf(value)
}

@Database(
    entities = [
        ProjectEntity::class,
        TaskEntity::class,
        NotificationEntity::class,
        DeliverableFileEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(GyamaConverters::class)
abstract class GyamaDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun taskDao(): TaskDao
    abstract fun notificationDao(): NotificationDao
    abstract fun deliverableDao(): DeliverableDao

    companion object {
        @Volatile
        private var INSTANCE: GyamaDatabase? = null

        fun getInstance(context: Context): GyamaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GyamaDatabase::class.java,
                    "gyama_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
