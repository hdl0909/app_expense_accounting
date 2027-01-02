package com.example.app_table;

import android.content.Context;
import android.database.Cursor;

import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

public class DatabaseClient {

    private static volatile DatabaseClient instance;

    private final AppDatabase database;

    private static final Migration MIGRATION_3_4 =
            new Migration(3, 4) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {


                    db.execSQL(
                            "CREATE TABLE IF NOT EXISTS " +
                                    "`expense_field_definitions` (" +
                                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                    "`categoryId` INTEGER NOT NULL, " +
                                    "`name` TEXT, " +
                                    "`fieldKey` TEXT, " +
                                    "`fieldType` TEXT, " +
                                    "`unit` TEXT, " +
                                    "`isRequired` INTEGER NOT NULL, " +
                                    "`sortOrder` INTEGER NOT NULL, " +
                                    "FOREIGN KEY(`categoryId`) " +
                                    "REFERENCES `expense_categories`(`id`) " +
                                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
                    );


                    db.execSQL(
                            "CREATE INDEX IF NOT EXISTS " +
                                    "`index_expense_field_definitions_categoryId` " +
                                    "ON `expense_field_definitions` (`categoryId`)"
                    );

                    db.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                                    "`index_expense_field_definitions_categoryId_fieldKey` " +
                                    "ON `expense_field_definitions` " +
                                    "(`categoryId`, `fieldKey`)"
                    );


                    db.execSQL(
                            "CREATE TABLE IF NOT EXISTS " +
                                    "`expense_field_values` (" +
                                    "`expenseId` INTEGER NOT NULL, " +
                                    "`fieldDefinitionId` INTEGER NOT NULL, " +
                                    "`value` TEXT, " +
                                    "PRIMARY KEY(`expenseId`, `fieldDefinitionId`), " +
                                    "FOREIGN KEY(`expenseId`) " +
                                    "REFERENCES `expenses`(`id`) " +
                                    "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                                    "FOREIGN KEY(`fieldDefinitionId`) " +
                                    "REFERENCES `expense_field_definitions`(`id`) " +
                                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
                    );


                    db.execSQL(
                            "CREATE INDEX IF NOT EXISTS " +
                                    "`index_expense_field_values_fieldDefinitionId` " +
                                    "ON `expense_field_values` (`fieldDefinitionId`)"
                    );
                }
            };

    private static final Migration MIGRATION_4_5 =
            new Migration(4, 5) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {
                    db.execSQL("ALTER TABLE expense_field_definitions " +
                            "ADD COLUMN isActive INTEGER NOT NULL DEFAULT 1");
                }
            };

    private static final Migration MIGRATION_5_6 =
            new Migration(5, 6) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {

                    db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `app_constants` (" +
                                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                    "`name` TEXT, " +
                                    "`value` TEXT, " +
                                    "`unit` TEXT)"
                    );

                    db.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                                    "`index_app_constants_name` " +
                                    "ON `app_constants` (`name`)"
                    );
                }
            };

    private static final Migration MIGRATION_6_7 =
            new Migration(6, 7) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {
                    db.execSQL("ALTER TABLE expense_field_values ADD COLUMN formulaExpression TEXT");
                    db.execSQL("ALTER TABLE expense_field_values ADD COLUMN calculatedValue TEXT");
                }
            };

    private static final Migration MIGRATION_7_8 =
            new Migration(7, 8) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `expense_attachments` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`expenseId` INTEGER NOT NULL, " +
                            "`fileName` TEXT, `mimeType` TEXT, `relativePath` TEXT, " +
                            "`fileSize` INTEGER NOT NULL, " +
                            "FOREIGN KEY(`expenseId`) REFERENCES `expenses`(`id`) " +
                            "ON UPDATE NO ACTION ON DELETE CASCADE)");
                    db.execSQL("CREATE INDEX IF NOT EXISTS " +
                            "`index_expense_attachments_expenseId` " +
                            "ON `expense_attachments` (`expenseId`)");
                }
            };


    private static final Migration MIGRATION_8_9 =
            new Migration(8, 9) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {
                    db.execSQL("ALTER TABLE expenses ADD COLUMN title TEXT");
                    db.execSQL("ALTER TABLE expenses ADD COLUMN isDraft INTEGER NOT NULL DEFAULT 0");
                    db.execSQL("ALTER TABLE expenses ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0");
                }
            };

    // Проверяет наличие столбца, чтобы миграции были безопасны
    // для баз, в которых часть изменений уже присутствует.
    private static boolean columnExists(
            SupportSQLiteDatabase db,
            String tableName,
            String columnName
    ) {
        try (Cursor cursor = db.query("PRAGMA table_info(`" + tableName + "`)") ) {
            int nameIndex = cursor.getColumnIndex("name");
            if (nameIndex < 0) return false;

            while (cursor.moveToNext()) {
                if (columnName.equals(cursor.getString(nameIndex))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addColumnIfMissing(
            SupportSQLiteDatabase db,
            String tableName,
            String columnName,
            String columnDefinition
    ) {
        if (!columnExists(db, tableName, columnName)) {
            db.execSQL("ALTER TABLE `" + tableName + "` ADD COLUMN `" +
                    columnName + "` " + columnDefinition);
        }
    }

    private static final Migration MIGRATION_9_10 =
            new Migration(9, 10) {
                @Override
                public void migrate(SupportSQLiteDatabase db) {
                    // Эти поля могли отсутствовать в некоторых базах версии 9,
                    // хотя по актуальной ExpenseEntity они обязательны.
                    addColumnIfMissing(db, "expenses", "title", "TEXT");
                    addColumnIfMissing(db, "expenses", "isDraft", "INTEGER NOT NULL DEFAULT 0");
                    addColumnIfMissing(db, "expenses", "sortOrder", "INTEGER NOT NULL DEFAULT 0");

                    // Варианты значений для полей типа CATEGORY.
                    addColumnIfMissing(db, "expense_field_definitions", "options", "TEXT");
                }
            };

    private DatabaseClient(Context context) {

        database = Room.databaseBuilder(
                        context.getApplicationContext(),
                        AppDatabase.class,
                        "expenses_database"
                )
                .addMigrations(
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10
                )
                .build();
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
