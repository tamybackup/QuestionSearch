package com.example.questionsearch

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Dao
interface QuestionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(questions: List<Question>): List<Long>

    @Query("SELECT * FROM questions")
    suspend fun getAll(): List<Question>

    @Query("SELECT * FROM questions WHERE bankId IN (:bankIds)")
    suspend fun getByBankIds(bankIds: List<Long>): List<Question>

    @Query("SELECT * FROM questions WHERE bankId = :bankId")
    suspend fun getByBankId(bankId: Long): List<Question>

    @Query("SELECT COUNT(*) FROM questions")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId")
    suspend fun countByBankId(bankId: Long): Int

    @Query("DELETE FROM questions WHERE bankId = :bankId")
    suspend fun deleteByBankId(bankId: Long)

    @Query("DELETE FROM questions")
    suspend fun clear()
}

@Dao
interface QuestionBankDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(bank: QuestionBank): Long

    @Query("SELECT * FROM question_banks ORDER BY createTime ASC")
    suspend fun getAll(): List<QuestionBank>

    @Query("SELECT * FROM question_banks WHERE id = :id")
    suspend fun getById(id: Long): QuestionBank?

    @Query("UPDATE question_banks SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE question_banks SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM question_banks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM question_banks WHERE enabled = 1 ORDER BY createTime ASC")
    suspend fun getEnabled(): List<QuestionBank>
}

@Database(entities = [Question::class, QuestionBank::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun questionDao(): QuestionDao
    abstract fun questionBankDao(): QuestionBankDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "question_search.db"
            ).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }

        /**
         * V1.0 -> V1.1：新增题库表 question_banks，题目表 questions 增加 bankId 列。
         * 迁移时创建一个"默认题库"，把已有题目全部归入该题库。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `question_banks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`createTime` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_question_banks_name` ON `question_banks` (`name`)"
                )
                // 创建默认题库
                db.execSQL(
                    "INSERT INTO `question_banks` (`name`, `enabled`, `createTime`) VALUES ('默认题库', 1, 0)"
                )
                // 给 questions 表加 bankId 列，默认归入默认题库（id=1）
                db.execSQL("ALTER TABLE `questions` ADD COLUMN `bankId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_bankId` ON `questions` (`bankId`)")
                // V1.0 的全局唯一索引改为「题库内唯一」，避免跨题库导入同一道题时冲突。
                db.execSQL("DROP INDEX IF EXISTS `index_questions_normalizedQuestion`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_questions_bankId_normalizedQuestion` " +
                        "ON `questions` (`bankId`, `normalizedQuestion`)"
                )
            }
        }
    }
}
