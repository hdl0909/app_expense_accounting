package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;

import java.util.List;

@Dao
public interface ConstantDao {

    @Query("SELECT * FROM app_constants ORDER BY name COLLATE NOCASE")
    List<ConstantEntity> getAll();

    @Query("SELECT * FROM app_constants WHERE id = :id LIMIT 1")
    ConstantEntity getById(int id);

    @Query("SELECT * FROM app_constants WHERE name = :name LIMIT 1")
    ConstantEntity getByName(String name);

    @Insert
    long insert(ConstantEntity constant);

    @Update
    void update(ConstantEntity constant);

    @Delete
    void delete(ConstantEntity constant);


    @Query("DELETE FROM app_constants")
    void deleteAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ConstantEntity> constants);
}
