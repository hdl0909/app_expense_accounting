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
    public long amount;
    public long date;
    public String description;

    // Название карточки, признак незавершённого черновика и ручной порядок.
    public String title;
    public boolean isDraft;
    public int sortOrder;

    public ExpenseEntity(int categoryId, long amount, long date, String description) {
        this.categoryId = categoryId;
        this.amount = amount;
        this.date = date;
        this.description = description;
        this.title = null;
        this.isDraft = false;
        this.sortOrder = 0;
    }
}
