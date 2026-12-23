package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "expenses",
        foreignKeys = @ForeignKey(
                entity = ExpenseCategoryEntity.class,
                parentColumns = "id",
                childColumns = "categoryId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index("categoryId")}
)
public class ExpenseEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int categoryId;

    // Сумма в копейках
    public long amount;

    // Дата и время в миллисекундах Unix
    public long date;

    // Необязательное описание
    public String description;

    public ExpenseEntity(
            int categoryId,
            long amount,
            long date,
            String description
    ) {
        this.categoryId = categoryId;
        this.amount = amount;
        this.date = date;
        this.description = description;
    }
}