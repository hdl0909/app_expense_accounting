
package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.Ignore;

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

    // Обычное значение или рассчитанный результат формулы.
    public String value;

    // Исходное выражение формулы.
    public String formulaExpression;

    // Последний рассчитанный результат формулы.
    String calculatedValue;

    // Конструктор для создания обычного значения.
    // Room не должен использовать его.
    @Ignore
    public ExpenseFieldValueEntity(
            int expenseId,
            int fieldDefinitionId,
            String value
    ) {
        this.expenseId = expenseId;
        this.fieldDefinitionId = fieldDefinitionId;
        this.value = value;
        this.formulaExpression = null;
        this.calculatedValue = null;
    }

    // Основной конструктор для Room.
    public ExpenseFieldValueEntity(
            int expenseId,
            int fieldDefinitionId,
            String value,
            String formulaExpression,
            String calculatedValue
    ) {
        this.expenseId = expenseId;
        this.fieldDefinitionId = fieldDefinitionId;
        this.value = value;
        this.formulaExpression = formulaExpression;
        this.calculatedValue = calculatedValue;
    }

    public String getCalculatedValue() {
        return calculatedValue;
    }

    public void setCalculatedValue(String calculatedValue) {
        this.calculatedValue = calculatedValue;
    }
}