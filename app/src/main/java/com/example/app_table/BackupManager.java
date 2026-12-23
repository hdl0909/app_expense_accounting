package com.example.app_table;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BackupManager {

    private static final int BACKUP_VERSION = 1;

    private BackupManager() {
    }

    /**
     * Создаёт JSON-резервную копию базы данных
     * и записывает её в выбранный пользователем файл.
     */
    public static void createBackup(Context context, Uri uri) throws Exception {
        if (uri == null) {
            throw new IllegalArgumentException("Не выбран файл для сохранения.");
        }

        AppDatabase database = DatabaseClient
                .getInstance(context)
                .getDatabase();

        JSONObject backup = new JSONObject();

        database.runInTransaction(() -> {
            try {
                backup.put("backupVersion", BACKUP_VERSION);
                backup.put("createdAt", System.currentTimeMillis());

                backup.put("objects", objectsToJson(
                        database.expenseObjectDao().getAllForBackup()
                ));

                backup.put("metadata", metadataToJson(
                        database.metadataDao().getAllForBackup()
                ));

                backup.put("categories", categoriesToJson(
                        database.expenseCategoryDao().getAllForBackup()
                ));

                backup.put("expenses", expensesToJson(
                        database.expenseDao().getAllForBackup()
                ));

            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        try (OutputStream output = context.getContentResolver()
                .openOutputStream(uri, "wt")) {

            if (output == null) {
                throw new Exception("Не удалось открыть файл для записи.");
            }

            output.write(backup.toString(2).getBytes(StandardCharsets.UTF_8));
            output.flush();
        }
    }

    /**
     * Восстанавливает базу данных из JSON-файла.
     * Сначала проверяет структуру и связи, затем заменяет данные
     * в одной транзакции.
     */
    public static void restoreBackup(Context context, Uri uri) throws Exception {
        if (uri == null) {
            throw new IllegalArgumentException("Не выбран файл резервной копии.");
        }

        String json = readFile(context, uri);
        JSONObject backup = new JSONObject(json);

        int version = backup.getInt("backupVersion");

        if (version != BACKUP_VERSION) {
            throw new Exception(
                    "Неподдерживаемая версия резервной копии: " + version
            );
        }

        // Сначала полностью разбираем и проверяем файл.
        // До завершения проверки текущая база не изменяется.
        List<ExpenseObjectEntity> objects =
                parseObjects(backup.getJSONArray("objects"));

        List<MetadataEntity> metadata =
                parseMetadata(backup.getJSONArray("metadata"));

        List<ExpenseCategoryEntity> categories =
                parseCategories(backup.getJSONArray("categories"));

        List<ExpenseEntity> expenses =
                parseExpenses(backup.getJSONArray("expenses"));

        validateData(objects, metadata, categories, expenses);

        AppDatabase database = DatabaseClient
                .getInstance(context)
                .getDatabase();

        // Полная замена данных выполняется атомарно.
        // Если операция завершится ошибкой, Room откатит транзакцию.
        database.runInTransaction(() -> {
            database.expenseDao().deleteAllForBackup();
            database.metadataDao().deleteAllForBackup();
            database.expenseCategoryDao().deleteAllForBackup();
            database.expenseObjectDao().deleteAllForBackup();

            database.expenseObjectDao().insertAllForBackup(objects);
            database.metadataDao().insertAllForBackup(metadata);
            database.expenseCategoryDao().insertAllForBackup(categories);
            database.expenseDao().insertAllForBackup(expenses);
        });
    }

    private static JSONArray objectsToJson(
            List<ExpenseObjectEntity> items
    ) throws Exception {
        JSONArray array = new JSONArray();

        for (ExpenseObjectEntity item : items) {
            JSONObject object = new JSONObject();
            object.put("id", item.id);
            object.put("name", item.name);
            array.put(object);
        }

        return array;
    }

    private static JSONArray metadataToJson(
            List<MetadataEntity> items
    ) throws Exception {
        JSONArray array = new JSONArray();

        for (MetadataEntity item : items) {
            JSONObject object = new JSONObject();
            object.put("id", item.id);
            object.put("objectId", item.objectId);
            object.put("key", item.key);
            object.put("value", item.value);
            array.put(object);
        }

        return array;
    }

    private static JSONArray categoriesToJson(
            List<ExpenseCategoryEntity> items
    ) throws Exception {
        JSONArray array = new JSONArray();

        for (ExpenseCategoryEntity item : items) {
            JSONObject object = new JSONObject();
            object.put("id", item.id);
            object.put("objectId", item.objectId);
            object.put("name", item.name);
            array.put(object);
        }

        return array;
    }

    private static JSONArray expensesToJson(
            List<ExpenseEntity> items
    ) throws Exception {
        JSONArray array = new JSONArray();

        for (ExpenseEntity item : items) {
            JSONObject object = new JSONObject();
            object.put("id", item.id);
            object.put("categoryId", item.categoryId);
            object.put("amount", item.amount);
            object.put("date", item.date);

            if (item.description == null) {
                object.put("description", JSONObject.NULL);
            } else {
                object.put("description", item.description);
            }

            array.put(object);
        }

        return array;
    }

    private static List<ExpenseObjectEntity> parseObjects(
            JSONArray array
    ) throws Exception {
        List<ExpenseObjectEntity> result = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);

            ExpenseObjectEntity entity =
                    new ExpenseObjectEntity(item.getString("name"));

            entity.id = item.getInt("id");
            result.add(entity);
        }

        return result;
    }

    private static List<MetadataEntity> parseMetadata(
            JSONArray array
    ) throws Exception {
        List<MetadataEntity> result = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);

            MetadataEntity entity = new MetadataEntity(
                    item.getInt("objectId"),
                    item.getString("key"),
                    item.getString("value")
            );

            entity.id = item.getInt("id");
            result.add(entity);
        }

        return result;
    }

    private static List<ExpenseCategoryEntity> parseCategories(
            JSONArray array
    ) throws Exception {
        List<ExpenseCategoryEntity> result = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);

            ExpenseCategoryEntity entity = new ExpenseCategoryEntity(
                    item.getInt("objectId"),
                    item.getString("name")
            );

            entity.id = item.getInt("id");
            result.add(entity);
        }

        return result;
    }

    private static List<ExpenseEntity> parseExpenses(
            JSONArray array
    ) throws Exception {
        List<ExpenseEntity> result = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);

            Object descriptionValue = item.get("description");
            String description = descriptionValue == JSONObject.NULL
                    ? null
                    : item.getString("description");

            ExpenseEntity entity = new ExpenseEntity(
                    item.getInt("categoryId"),
                    item.getLong("amount"),
                    item.getLong("date"),
                    description
            );

            entity.id = item.getInt("id");
            result.add(entity);
        }

        return result;
    }

    /**
     * Проверяет уникальность ID и корректность внешних ключей.
     */
    private static void validateData(
            List<ExpenseObjectEntity> objects,
            List<MetadataEntity> metadata,
            List<ExpenseCategoryEntity> categories,
            List<ExpenseEntity> expenses
    ) throws Exception {

        Set<Integer> objectIds = new HashSet<>();
        Set<Integer> metadataIds = new HashSet<>();
        Set<Integer> categoryIds = new HashSet<>();
        Set<Integer> expenseIds = new HashSet<>();

        for (ExpenseObjectEntity item : objects) {
            if (item.id <= 0 || !objectIds.add(item.id) || item.name == null) {
                throw new Exception("Некорректные данные объектов в резервной копии.");
            }
        }

        for (MetadataEntity item : metadata) {
            if (item.id <= 0 || !metadataIds.add(item.id)
                    || !objectIds.contains(item.objectId)
                    || item.key == null || item.value == null) {
                throw new Exception("Некорректные дополнительные поля в резервной копии.");
            }
        }

        for (ExpenseCategoryEntity item : categories) {
            if (item.id <= 0 || !categoryIds.add(item.id)
                    || !objectIds.contains(item.objectId)
                    || item.name == null) {
                throw new Exception("Некорректные категории в резервной копии.");
            }
        }

        for (ExpenseEntity item : expenses) {
            if (item.id <= 0 || !expenseIds.add(item.id)
                    || !categoryIds.contains(item.categoryId)) {
                throw new Exception("Некорректные расходы в резервной копии.");
            }
        }
    }

    private static String readFile(Context context, Uri uri) throws Exception {
        try (InputStream input = context.getContentResolver()
                .openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            if (input == null) {
                throw new Exception("Не удалось открыть файл резервной копии.");
            }

            byte[] buffer = new byte[8192];
            int length;

            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
            }

            return output.toString(StandardCharsets.UTF_8.name());
        }
    }
}
