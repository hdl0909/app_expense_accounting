package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "expense_categories",
        foreignKeys = @ForeignKey(
                entity = ExpenseObjectEntity.class,
                parentColumns = "id",
                childColumns = "objectId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index("objectId")}
)
public class ExpenseCategoryEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int objectId;

    public String name;

    public ExpenseCategoryEntity(int objectId, String name) {
        this.objectId = objectId;
        this.name = name;
    }
}