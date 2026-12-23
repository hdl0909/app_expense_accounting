package com.example.app_table;

import android.content.Context;

import androidx.room.Room;

public class DatabaseClient {

    private static volatile DatabaseClient instance;

    private final AppDatabase database;

    private DatabaseClient(Context context) {

        database = Room.databaseBuilder(
                context.getApplicationContext(),
                AppDatabase.class,
                "expenses_database"
        ).build();
    }

    public static DatabaseClient getInstance(Context context) {

        if (instance == null) {
            synchronized (DatabaseClient.class) {

                if (instance == null) {
                    instance = new DatabaseClient(context);
                }
            }
        }

        return instance;
    }

    public AppDatabase getDatabase() {
        return database;
    }
}