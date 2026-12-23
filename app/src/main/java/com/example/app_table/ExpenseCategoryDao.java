package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;

import java.util.List;

@Dao
public interface ExpenseCategoryDao {

    @Query("SELECT * FROM expense_categories WHERE objectId = :objectId ORDER BY id ASC")
    List<ExpenseCategoryEntity> getByObjectId(int objectId);

    @Query("SELECT * FROM expense_categories WHERE id = :categoryId")
    ExpenseCategoryEntity getById(int categoryId);

    @Query("SELECT * FROM expense_categories")
    List<ExpenseCategoryEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseCategoryEntity> categories);

    @Query("DELETE FROM expense_categories")
    void deleteAllForBackup();

    @Insert
    long insert(ExpenseCategoryEntity category);

    @Update
    void update(ExpenseCategoryEntity category);

    @Delete
    void delete(ExpenseCategoryEntity category);

    @Query("DELETE FROM expense_categories WHERE objectId = :objectId")
    void deleteByObjectId(int objectId);
}