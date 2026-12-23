
package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ExpenseFieldValueDao {

    @Query(
            "SELECT * FROM expense_field_values " +
                    "WHERE expenseId = :expenseId"
    )
    List<ExpenseFieldValueEntity> getByExpenseId(int expenseId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<ExpenseFieldValueEntity> values);

    @Query(
            "DELETE FROM expense_field_values " +
                    "WHERE expenseId = :expenseId"
    )
    void deleteByExpenseId(int expenseId);

    @Query("SELECT * FROM expense_field_values")
    List<ExpenseFieldValueEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(
            List<ExpenseFieldValueEntity> values
    );

    @Query("DELETE FROM expense_field_values")
    void deleteAllForBackup();
}
