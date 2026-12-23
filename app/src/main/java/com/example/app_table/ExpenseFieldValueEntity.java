package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

@Entity(
        tableName = "expense_field_values",
        primaryKeys = {"expenseId", "fieldDefinitionId"},
        foreignKeys = {
                @ForeignKey(
                        entity = ExpenseEntity.class,
                        parentColumns = "id",
                        childColumns = "expenseId",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = ExpenseFieldDefinitionEntity.class,
                        parentColumns = "id",
                        childColumns = "fieldDefinitionId",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {
                @Index("fieldDefinitionId")
        }
)
public class ExpenseFieldValueEntity {

    public int expenseId;

    public int fieldDefinitionId;

    public String value;

    public ExpenseFieldValueEntity(
            int expenseId,
            int fieldDefinitionId,
            String value
    ) {
        this.expenseId = expenseId;
        this.fieldDefinitionId = fieldDefinitionId;
        this.value = value;
    }
}
