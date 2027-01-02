package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;
import java.util.List;

@Dao
public interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE categoryId = :categoryId ORDER BY CASE WHEN sortOrder > 0 THEN 0 ELSE 1 END, sortOrder ASC, date DESC, id DESC")
    List<ExpenseEntity> getByCategoryId(int categoryId);

    @Query("SELECT * FROM expenses WHERE id = :expenseId")
    ExpenseEntity getById(int expenseId);

    @Query("SELECT * FROM expenses")
    List<ExpenseEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseEntity> expenses);

    @Query("DELETE FROM expenses")
    void deleteAllForBackup();

    @Insert
    long insert(ExpenseEntity expense);

    @Update
    void update(ExpenseEntity expense);

    @Delete
    void delete(ExpenseEntity expense);

    @Query("DELETE FROM expenses WHERE categoryId = :categoryId")
    void deleteByCategoryId(int categoryId);
}
