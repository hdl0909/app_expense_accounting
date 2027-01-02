package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;

import java.util.List;

@Dao
public interface ExpenseFieldDefinitionDao {

    @Query("SELECT * FROM expense_field_definitions WHERE templateId = :templateId AND isActive = 1 ORDER BY sortOrder ASC, id ASC")
    List<ExpenseFieldDefinitionEntity> getByTemplateId(int templateId);

    @Query("SELECT * FROM expense_field_definitions WHERE categoryId = :categoryId AND templateId = :templateId AND isActive = 1 ORDER BY sortOrder ASC, id ASC")
    List<ExpenseFieldDefinitionEntity> getByTemplateIdAndCategoryId(int templateId, int categoryId);

    @Query(
            "SELECT * FROM expense_field_definitions " +
                    "WHERE categoryId = :categoryId AND isActive = 1 " +
                    "ORDER BY sortOrder ASC, id ASC"
    )
    List<ExpenseFieldDefinitionEntity> getByCategoryId(
            int categoryId
    );

    @Query(
            "SELECT * FROM expense_field_definitions " +
                    "WHERE id = :id"
    )
    ExpenseFieldDefinitionEntity getById(int id);

    @Insert
    long insert(ExpenseFieldDefinitionEntity field);

    @Update
    void update(ExpenseFieldDefinitionEntity field);

    @Delete
    void delete(ExpenseFieldDefinitionEntity field);

    @Query("UPDATE expense_field_definitions SET isActive = 0 WHERE id = :fieldId")
    void deactivate(int fieldId);

    @Query("SELECT * FROM expense_field_definitions WHERE id IN (:ids)")
    List<ExpenseFieldDefinitionEntity> getByIds(List<Integer> ids);

    @Query("SELECT * FROM expense_field_definitions")
    List<ExpenseFieldDefinitionEntity> getAllForBackup();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAllForBackup(
            List<ExpenseFieldDefinitionEntity> fields
    );

    @Query("DELETE FROM expense_field_definitions")
    void deleteAllForBackup();
}
