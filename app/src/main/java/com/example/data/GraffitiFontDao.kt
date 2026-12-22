package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GraffitiFontDao {
    @Query("SELECT * FROM graffiti_fonts ORDER BY isFavorite DESC, id ASC")
    fun getAllFonts(): Flow<List<GraffitiFontEntity>>

    @Query("SELECT * FROM graffiti_fonts WHERE styleCategory = :category ORDER BY isFavorite DESC, id ASC")
    fun getFontsByCategory(category: String): Flow<List<GraffitiFontEntity>>

    @Query("SELECT * FROM graffiti_fonts WHERE isFavorite = 1 ORDER BY id ASC")
    fun getFavoriteFonts(): Flow<List<GraffitiFontEntity>>

    @Query("SELECT * FROM graffiti_fonts WHERE isSelected = 1 LIMIT 1")
    fun getSelectedFont(): Flow<GraffitiFontEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFont(font: GraffitiFontEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllFonts(fonts: List<GraffitiFontEntity>)

    @Update
    suspend fun updateFont(font: GraffitiFontEntity)

    @Query("UPDATE graffiti_fonts SET isFavorite = :isFavorite WHERE id = :fontId")
    suspend fun setFavorite(fontId: Long, isFavorite: Boolean)

    @Query("UPDATE graffiti_fonts SET isSelected = 0")
    suspend fun clearAllSelections()

    @Query("UPDATE graffiti_fonts SET isSelected = 1 WHERE id = :fontId")
    suspend fun markSelected(fontId: Long)

    @Transaction
    suspend fun selectFontTransaction(fontId: Long) {
        clearAllSelections()
        markSelected(fontId)
    }

    @Query("DELETE FROM graffiti_fonts WHERE id = :fontId")
    suspend fun deleteFontById(fontId: Long)

    @Query("SELECT COUNT(*) FROM graffiti_fonts")
    suspend fun getFontCount(): Int
}
