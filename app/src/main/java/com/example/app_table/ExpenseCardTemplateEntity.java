package com.example.app_table;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Общий шаблон карточки для всех родителей одного уровня. */
@Entity(tableName = "expense_card_templates",
        foreignKeys = {
                @ForeignKey(entity = ExpenseCategoryEntity.class, parentColumns = "id", childColumns = "categoryId", onDelete = ForeignKey.CASCADE),
                @ForeignKey(entity = ExpenseCardTemplateEntity.class, parentColumns = "id", childColumns = "parentTemplateId", onDelete = ForeignKey.CASCADE)
        },
        indices = {@Index("categoryId"), @Index("parentTemplateId")})
public class ExpenseCardTemplateEntity {
    @PrimaryKey(autoGenerate = true) public int id;
    public int categoryId;
    /** NULL для корневого шаблона категории. */
    public Integer parentTemplateId;
    public String name;
    @ColumnInfo(defaultValue = "0")
    public int sortOrder;

    public ExpenseCardTemplateEntity(int categoryId, Integer parentTemplateId, String name, int sortOrder) {
        this.categoryId = categoryId;
        this.parentTemplateId = parentTemplateId;
        this.name = name;
        this.sortOrder = sortOrder;
    }
}
