package com.example.app_table;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import java.util.List;

@Dao
public interface ExpenseCardTemplateDao {
    @Query("SELECT * FROM expense_card_templates WHERE categoryId = :categoryId AND parentTemplateId IS NULL ORDER BY id LIMIT 1")
    ExpenseCardTemplateEntity getRootTemplate(int categoryId);

    @Query("SELECT * FROM expense_card_templates WHERE parentTemplateId = :parentTemplateId ORDER BY sortOrder, id")
    List<ExpenseCardTemplateEntity> getChildren(int parentTemplateId);

    @Query("SELECT * FROM expense_card_templates WHERE id = :id LIMIT 1")
    ExpenseCardTemplateEntity getById(int id);

    @Query("SELECT * FROM expense_card_templates WHERE categoryId = :categoryId AND ((parentTemplateId IS NULL AND :parentTemplateId IS NULL) OR parentTemplateId = :parentTemplateId) AND lower(name) = lower(:name) LIMIT 1")
    ExpenseCardTemplateEntity findByName(int categoryId, Integer parentTemplateId, String name);

    @Insert
    long insert(ExpenseCardTemplateEntity template);

    @Update
    void update(ExpenseCardTemplateEntity template);

    @Query("SELECT * FROM expense_card_templates ORDER BY id")
    List<ExpenseCardTemplateEntity> getAllForBackup();

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    void insertAllForBackup(List<ExpenseCardTemplateEntity> templates);

    @Query("DELETE FROM expense_card_templates")
    void deleteAllForBackup();
}
