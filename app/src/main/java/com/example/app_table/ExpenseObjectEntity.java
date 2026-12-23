package com.example.app_table;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "expense_objects")
public class ExpenseObjectEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String name;

    public ExpenseObjectEntity(String name) {
        this.name = name;
    }
}