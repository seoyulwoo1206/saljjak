package app.saljjak.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.saljjak.security.KeyManager
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        TrackedAppEntity::class,
        RoomEntity::class,
        MessageEntity::class,
        MediaEntity::class,
        ExclusionEntity::class,
        KeywordRuleEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackedApps(): TrackedAppDao
    abstract fun rooms(): RoomDao
    abstract fun messages(): MessageDao
    abstract fun media(): MediaDao
    abstract fun exclusions(): ExclusionDao
    abstract fun keywordRules(): KeywordRuleDao

    companion object {
        @Volatile private var libraryLoaded = false

        /**
         * SQLCipher(AES-256)로 암호화된 DB를 연다.
         * 스키마가 바뀌면 version을 올리고 Migration을 추가한다(파괴적 마이그레이션 금지: 사용자 기록 보존).
         */
        fun open(context: Context, passphrase: ByteArray): AppDatabase {
            if (!libraryLoaded) {
                System.loadLibrary("sqlcipher")
                libraryLoaded = true
            }
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(context, AppDatabase::class.java, KeyManager.DB_FILE_NAME)
                .openHelperFactory(factory)
                .addMigrations(*Migrations.ALL)
                .build()
        }
    }
}

object Migrations {
    /** 향후 스키마 변경 시 여기에 Migration(n, n+1)을 추가한다. */
    /** 1.0.2: 내가 보낸 메시지 표시 */
    private val V1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `isMine` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val ALL: Array<Migration> = arrayOf(V1_2)
}
