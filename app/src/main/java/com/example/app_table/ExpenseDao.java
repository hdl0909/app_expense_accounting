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

    // Получить все расходы категории
    // Сначала отображаются самые новые
    @Query("SELECT * FROM expenses " +
            "WHERE categoryId = :categoryId " +
            "ORDER BY date DESC")
    List<ExpenseEntity> getByCategoryId(int categoryId);

    // Получить расход по ID
    @Query("SELECT * FROM expenses WHERE id = :expenseId")
    ExpenseEntity getById(int expenseId);

    @Query("SELECT * FROM expenses")
    List<ExpenseEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseEntity> expenses);

    @Query("DELETE FROM expenses")
    void deleteAllForBackup();

    // Добавить расход
    @Insert
    long insert(ExpenseEntity expense);

    // Изменить расход
    @Update
    void update(ExpenseEntity expense);

    // Удалить расход
    @Delete
    void delete(ExpenseEntity expense);

    // Удалить все расходы категории
    @Query("DELETE FROM expenses WHERE categoryId = :categoryId")
    void deleteByCategoryId(int categoryId);
}