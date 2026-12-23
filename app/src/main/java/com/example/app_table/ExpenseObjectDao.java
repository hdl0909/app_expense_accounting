package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;

import java.util.List;

@Dao
public interface ExpenseObjectDao {

    // Получить все объекты
    @Query("SELECT * FROM expense_objects ORDER BY id ASC")
    List<ExpenseObjectEntity> getAll();

    // Получить объект по ID
    @Query("SELECT * FROM expense_objects WHERE id = :objectId")
    ExpenseObjectEntity getById(int objectId);

    @Query("SELECT * FROM expense_objects")
    List<ExpenseObjectEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseObjectEntity> objects);

    @Query("DELETE FROM expense_objects")
    void deleteAllForBackup();

    // Добавить новый объект
    @Insert
    long insert(ExpenseObjectEntity object);

    // Обновить объект
    @Update
    void update(ExpenseObjectEntity object);

    // Удалить объект
    @Delete
    void delete(ExpenseObjectEntity object);
}