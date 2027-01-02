package com.example.app_table;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "expense_field_definitions",
        foreignKeys = @ForeignKey(
                entity = ExpenseCategoryEntity.class,
                parentColumns = "id",
                childColumns = "categoryId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {
                @Index("categoryId"),
                @Index("templateId"),
                @Index(
                        value = {"categoryId", "fieldKey"},
                        unique = true
                )
        }
)
public class ExpenseFieldDefinitionEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int categoryId;

    /** Шаблон уровня, которому принадлежит поле. */
    @ColumnInfo(defaultValue = "0")
    public int templateId;

    public String name;

    public String fieldKey;

    // NUMBER или TEXT
    public String fieldType;

    // Например: кг, шт., кВт·ч, литры
    public String unit;

    // Допустимые значения для поля типа CATEGORY, разделённые переводом строки.
    public String options;

    public boolean isRequired;

    // Неактивные поля скрыты из новых форм, но их старые значения сохраняются.
    @ColumnInfo(defaultValue = "1")
    public boolean isActive = true;

    public int sortOrder;

    public ExpenseFieldDefinitionEntity(
            int categoryId,
            String name,
            String fieldKey,
            String fieldType,
            String unit,
            boolean isRequired,
            int sortOrder
    ) {
        this.categoryId = categoryId;
        this.templateId = 0;
        this.name = name;
        this.fieldKey = fieldKey;
        this.fieldType = fieldType;
        this.unit = unit;
        this.isRequired = isRequired;
        this.sortOrder = sortOrder;
    }
}
