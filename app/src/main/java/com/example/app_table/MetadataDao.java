package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;

import java.util.List;

@Dao
public interface MetadataDao {

    // Получить все дополнительные поля объекта
    @Query("SELECT * FROM metadata_fields WHERE objectId = :objectId")
    List<MetadataEntity> getByObjectId(int objectId);

    @Query("SELECT * FROM metadata_fields")
    List<MetadataEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<MetadataEntity> metadata);

    @Query("DELETE FROM metadata_fields")
    void deleteAllForBackup();

    // Добавить одно дополнительное поле
    @Insert
    long insert(MetadataEntity metadata);

    // Добавить несколько дополнительных полей
    @Insert
    void insertAll(List<MetadataEntity> metadata);

    // Обновить дополнительное поле
    @Update
    void update(MetadataEntity metadata);

    // Удалить дополнительное поле
    @Delete
    void delete(MetadataEntity metadata);

    // Удалить все дополнительные поля объекта
    @Query("DELETE FROM metadata_fields WHERE objectId = :objectId")
    void deleteByObjectId(int objectId);
}