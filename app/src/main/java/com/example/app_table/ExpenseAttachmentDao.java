package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ExpenseAttachmentDao {
    @Query("SELECT * FROM expense_attachments WHERE expenseId = :expenseId ORDER BY id")
    List<ExpenseAttachmentEntity> getByExpenseId(int expenseId);

    @Query("SELECT * FROM expense_attachments ORDER BY id")
    List<ExpenseAttachmentEntity> getAll();

    @Insert
    long insert(ExpenseAttachmentEntity attachment);

    @Delete
    void delete(ExpenseAttachmentEntity attachment);

    @Query("DELETE FROM expense_attachments WHERE expenseId = :expenseId")
    void deleteByExpenseId(int expenseId);

    @Query("DELETE FROM expense_attachments")
    void deleteAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseAttachmentEntity> attachments);
}
