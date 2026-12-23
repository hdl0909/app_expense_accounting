package com.example.app_table;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(
        entities = {
                ExpenseObjectEntity.class,
                MetadataEntity.class,
                ExpenseCategoryEntity.class,
                ExpenseEntity.class
        },
        version = 3,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    public abstract ExpenseObjectDao expenseObjectDao();

    public abstract MetadataDao metadataDao();

    public abstract ExpenseCategoryDao expenseCategoryDao();

    public abstract ExpenseDao expenseDao();
}