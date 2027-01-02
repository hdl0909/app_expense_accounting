package com.example.app_table;

import android.content.Context;
import android.content.SharedPreferences;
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
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import android.util.Base64;

/**
 * Экспорт и восстановление всех пользовательских данных приложения.
 *
 * Версия 1 — старый формат без пользовательских полей расходов,
 * значений полей и глобальных констант.
 * Версия 2 — полный формат, включая формулы.
 */
public final class BackupManager {

    private static final int BACKUP_VERSION = 5;
    private static final int MIN_SUPPORTED_VERSION = 1;

    private BackupManager() {
    }

    public static void createBackup(Context context, Uri uri) throws Exception {
        if (uri == null) {
            throw new IllegalArgumentException("Не выбран файл для сохранения.");
        }

        AppDatabase database = DatabaseClient.getInstance(context).getDatabase();
        JSONObject backup = new JSONObject();

        database.runInTransaction(() -> {
            try {
                backup.put("backupVersion", BACKUP_VERSION);
                backup.put("createdAt", System.currentTimeMillis());

                backup.put("objects", objectsToJson(
                        database.expenseObjectDao().getAllForBackup()));
                backup.put("metadata", metadataToJson(
                        database.metadataDao().getAllForBackup()));
                backup.put("categories", categoriesToJson(
                        database.expenseCategoryDao().getAllForBackup()));
                backup.put("cardTemplates", cardTemplatesToJson(
                        database.expenseCardTemplateDao().getAllForBackup()));
                backup.put("expenses", expensesToJson(
                        database.expenseDao().getAllForBackup()));
                backup.put("fieldDefinitions", fieldDefinitionsToJson(
                        database.expenseFieldDefinitionDao().getAllForBackup()));
                backup.put("fieldValues", fieldValuesToJson(
                        database.expenseFieldValueDao().getAllForBackup()));
                backup.put("constants", constantsToJson(
                        database.constantDao().getAll()));
                backup.put("attachments", attachmentsToJson(context,
                        database.expenseAttachmentDao().getAll()));

                // Сохранённые графики хранятся в SharedPreferences отдельно от Room.
                JSONObject charts = new JSONObject();
                SharedPreferences chartPreferences = context.getSharedPreferences(
                        "expense_charts", Context.MODE_PRIVATE);
                for (java.util.Map.Entry<String, ?> entry : chartPreferences.getAll().entrySet()) {
                    if (entry.getValue() instanceof String) {
                        charts.put(entry.getKey(), (String) entry.getValue());
                    }
                }
                backup.put("charts", charts);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        try (OutputStream output = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) {
                throw new Exception("Не удалось открыть файл для записи.");
            }
            output.write(backup.toString(2).getBytes(StandardCharsets.UTF_8));
            output.flush();
        }
    }

    public static void restoreBackup(Context context, Uri uri) throws Exception {
        if (uri == null) {
            throw new IllegalArgumentException("Не выбран файл резервной копии.");
        }

        JSONObject backup = new JSONObject(readFile(context, uri));
        int version = backup.getInt("backupVersion");
        if (version < MIN_SUPPORTED_VERSION || version > BACKUP_VERSION) {
            throw new Exception("Неподдерживаемая версия резервной копии: " + version);
        }

        // В старом формате этих массивов нет — для них используем пустые списки.
        List<ExpenseObjectEntity> objects = parseObjects(backup.getJSONArray("objects"));
        List<MetadataEntity> metadata = parseMetadata(backup.getJSONArray("metadata"));
        List<ExpenseCategoryEntity> categories = parseCategories(backup.getJSONArray("categories"));
        List<ExpenseEntity> expenses = parseExpenses(backup.getJSONArray("expenses"));
        List<ExpenseCardTemplateEntity> templates = version >= 5 && backup.has("cardTemplates")
                ? parseCardTemplates(backup.getJSONArray("cardTemplates"))
                : new ArrayList<>();

        List<ExpenseFieldDefinitionEntity> definitions =
                version >= 2 && backup.has("fieldDefinitions")
                        ? parseFieldDefinitions(backup.getJSONArray("fieldDefinitions"))
                        : new ArrayList<>();

        List<ExpenseFieldValueEntity> values =
                version >= 2 && backup.has("fieldValues")
                        ? parseFieldValues(backup.getJSONArray("fieldValues"))
                        : new ArrayList<>();

        List<ConstantEntity> constants =
                version >= 2 && backup.has("constants")
                        ? parseConstants(backup.getJSONArray("constants"))
                        : new ArrayList<>();

        validateData(objects, metadata, categories, expenses, definitions, values, constants);

        AppDatabase database = DatabaseClient.getInstance(context).getDatabase();
        JSONArray attachmentJson = version >= 3 && backup.has("attachments")
                ? backup.getJSONArray("attachments") : new JSONArray();

        // Сначала удаляем дочерние записи, затем родительские.
        // Восстановление полностью атомарное: при ошибке Room откатит транзакцию.
        database.runInTransaction(() -> {
            database.expenseFieldValueDao().deleteAllForBackup();
            database.expenseDao().deleteAllForBackup();
            database.expenseFieldDefinitionDao().deleteAllForBackup();
            database.expenseCardTemplateDao().deleteAllForBackup();
            database.expenseCategoryDao().deleteAllForBackup();
            database.metadataDao().deleteAllForBackup();
            database.expenseObjectDao().deleteAllForBackup();
            database.constantDao().deleteAllForBackup();
            database.expenseAttachmentDao().deleteAllForBackup();

            database.expenseObjectDao().insertAllForBackup(objects);
            database.metadataDao().insertAllForBackup(metadata);
            database.expenseCategoryDao().insertAllForBackup(categories);
            if (!templates.isEmpty()) {
                database.expenseCardTemplateDao().insertAllForBackup(templates);
            } else {
                // Совместимость со старыми резервными копиями без иерархии карточек.
                for (ExpenseCategoryEntity category : categories) {
                    ExpenseCardTemplateEntity root = new ExpenseCardTemplateEntity(
                            category.id, null, "Основная карточка", 0);
                    root.id = (int) database.expenseCardTemplateDao().insert(root);
                    for (ExpenseEntity expense : expenses) {
                        if (expense.categoryId == category.id && expense.parentExpenseId == null) {
                            expense.templateId = root.id;
                        }
                    }
                    for (ExpenseFieldDefinitionEntity field : definitions) {
                        if (field.categoryId == category.id) field.templateId = root.id;
                    }
                }
            }
            database.expenseFieldDefinitionDao().insertAllForBackup(definitions);
            database.expenseDao().insertAllForBackup(expenses);
            database.expenseFieldValueDao().insertAllForBackup(values);
            database.constantDao().insertAllForBackup(constants);
        });

        restoreAttachments(context, database, attachmentJson);

        // Восстанавливаем сохранённые графики и их настройки для всех категорий.
        if (version >= 4 && backup.has("charts")) {
            JSONObject charts = backup.getJSONObject("charts");
            SharedPreferences chartPreferences = context.getSharedPreferences(
                    "expense_charts", Context.MODE_PRIVATE);
            SharedPreferences.Editor editor = chartPreferences.edit().clear();
            java.util.Iterator<String> keys = charts.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                editor.putString(key, charts.optString(key, "[]"));
            }
            editor.apply();
        } else {
            // В старой копии графиков нет — очищаем их, чтобы не оставить настройки
            // от ранее установленной базы с другими идентификаторами категорий.
            context.getSharedPreferences("expense_charts", Context.MODE_PRIVATE)
                    .edit().clear().apply();
        }

        // Пересчитываем формулы только после восстановления всех полей и констант.
        FormulaRecalculator.recalculateAll(database);
    }

    private static JSONArray objectsToJson(List<ExpenseObjectEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseObjectEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("name", item.name);
            array.put(json);
        }
        return array;
    }

    private static JSONArray metadataToJson(List<MetadataEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (MetadataEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("objectId", item.objectId);
            json.put("key", item.key);
            json.put("value", item.value);
            array.put(json);
        }
        return array;
    }

    private static JSONArray categoriesToJson(List<ExpenseCategoryEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseCategoryEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("objectId", item.objectId);
            json.put("name", item.name);
            array.put(json);
        }
        return array;
    }

    private static JSONArray cardTemplatesToJson(List<ExpenseCardTemplateEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseCardTemplateEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("categoryId", item.categoryId);
            if (item.parentTemplateId == null) json.put("parentTemplateId", JSONObject.NULL);
            else json.put("parentTemplateId", item.parentTemplateId);
            putNullable(json, "name", item.name);
            json.put("sortOrder", item.sortOrder);
            array.put(json);
        }
        return array;
    }

    private static JSONArray expensesToJson(List<ExpenseEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("categoryId", item.categoryId);
            if (item.parentExpenseId == null) json.put("parentExpenseId", JSONObject.NULL);
            else json.put("parentExpenseId", item.parentExpenseId);
            json.put("templateId", item.templateId);
            json.put("amount", item.amount);
            json.put("date", item.date);
            putNullable(json, "description", item.description);
            putNullable(json, "title", item.title);
            json.put("isDraft", item.isDraft);
            json.put("sortOrder", item.sortOrder);
            array.put(json);
        }
        return array;
    }

    private static JSONArray fieldDefinitionsToJson(
            List<ExpenseFieldDefinitionEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseFieldDefinitionEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("categoryId", item.categoryId);
            json.put("templateId", item.templateId);
            putNullable(json, "name", item.name);
            putNullable(json, "fieldKey", item.fieldKey);
            putNullable(json, "fieldType", item.fieldType);
            putNullable(json, "unit", item.unit);
            json.put("isRequired", item.isRequired);
            json.put("isActive", item.isActive);
            json.put("sortOrder", item.sortOrder);
            array.put(json);
        }
        return array;
    }

    private static JSONArray fieldValuesToJson(List<ExpenseFieldValueEntity> items)
            throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseFieldValueEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("expenseId", item.expenseId);
            json.put("fieldDefinitionId", item.fieldDefinitionId);
            putNullable(json, "value", item.value);
            putNullable(json, "formulaExpression", item.formulaExpression);
            putNullable(json, "calculatedValue", item.getCalculatedValue());
            array.put(json);
        }
        return array;
    }

    private static JSONArray constantsToJson(List<ConstantEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ConstantEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            putNullable(json, "name", item.name);
            putNullable(json, "value", item.value);
            putNullable(json, "unit", item.unit);
            array.put(json);
        }
        return array;
    }

    private static void putNullable(JSONObject json, String key, String value)
            throws Exception {
        json.put(key, value == null ? JSONObject.NULL : value);
    }

    private static String nullableString(JSONObject json, String key) throws Exception {
        if (!json.has(key) || json.isNull(key)) return null;
        return json.getString(key);
    }

    private static List<ExpenseObjectEntity> parseObjects(JSONArray array) throws Exception {
        List<ExpenseObjectEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            ExpenseObjectEntity entity = new ExpenseObjectEntity(item.getString("name"));
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static List<MetadataEntity> parseMetadata(JSONArray array) throws Exception {
        List<MetadataEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            MetadataEntity entity = new MetadataEntity(
                    item.getInt("objectId"), item.getString("key"), item.getString("value"));
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static List<ExpenseCategoryEntity> parseCategories(JSONArray array) throws Exception {
        List<ExpenseCategoryEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            ExpenseCategoryEntity entity = new ExpenseCategoryEntity(
                    item.getInt("objectId"), item.getString("name"));
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static List<ExpenseCardTemplateEntity> parseCardTemplates(JSONArray array) throws Exception {
        List<ExpenseCardTemplateEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            Integer parentId = item.isNull("parentTemplateId") ? null : item.optInt("parentTemplateId");
            ExpenseCardTemplateEntity entity = new ExpenseCardTemplateEntity(
                    item.getInt("categoryId"), parentId, nullableString(item, "name"),
                    item.optInt("sortOrder", 0));
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static List<ExpenseEntity> parseExpenses(JSONArray array) throws Exception {
        List<ExpenseEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            ExpenseEntity entity = new ExpenseEntity(
                    item.getInt("categoryId"),
                    item.getLong("amount"),
                    item.getLong("date"),
                    nullableString(item, "description"));
            entity.parentExpenseId = item.isNull("parentExpenseId") ? null : item.optInt("parentExpenseId");
            entity.templateId = item.optInt("templateId", 0);
            entity.title = nullableString(item, "title");
            entity.isDraft = item.optBoolean("isDraft", false);
            entity.sortOrder = item.optInt("sortOrder", 0);
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static List<ExpenseFieldDefinitionEntity> parseFieldDefinitions(JSONArray array)
            throws Exception {
        List<ExpenseFieldDefinitionEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            ExpenseFieldDefinitionEntity entity = new ExpenseFieldDefinitionEntity(
                    item.getInt("categoryId"),
                    nullableString(item, "name"),
                    nullableString(item, "fieldKey"),
                    nullableString(item, "fieldType"),
                    nullableString(item, "unit"),
                    item.optBoolean("isRequired", false),
                    item.optInt("sortOrder", 0));
            entity.id = item.getInt("id");
            entity.templateId = item.optInt("templateId", 0);
            entity.isActive = item.optBoolean("isActive", true);
            result.add(entity);
        }
        return result;
    }

    private static List<ExpenseFieldValueEntity> parseFieldValues(JSONArray array)
            throws Exception {
        List<ExpenseFieldValueEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            result.add(new ExpenseFieldValueEntity(
                    item.getInt("expenseId"),
                    item.getInt("fieldDefinitionId"),
                    nullableString(item, "value"),
                    nullableString(item, "formulaExpression"),
                    nullableString(item, "calculatedValue")));
        }
        return result;
    }

    private static List<ConstantEntity> parseConstants(JSONArray array) throws Exception {
        List<ConstantEntity> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            ConstantEntity entity = new ConstantEntity(
                    nullableString(item, "name"),
                    nullableString(item, "value"),
                    nullableString(item, "unit"));
            entity.id = item.getInt("id");
            result.add(entity);
        }
        return result;
    }

    private static void validateData(
            List<ExpenseObjectEntity> objects,
            List<MetadataEntity> metadata,
            List<ExpenseCategoryEntity> categories,
            List<ExpenseEntity> expenses,
            List<ExpenseFieldDefinitionEntity> definitions,
            List<ExpenseFieldValueEntity> values,
            List<ConstantEntity> constants) throws Exception {

        Set<Integer> objectIds = new HashSet<>();
        Set<Integer> metadataIds = new HashSet<>();
        Set<Integer> categoryIds = new HashSet<>();
        Set<Integer> expenseIds = new HashSet<>();
        Set<Integer> definitionIds = new HashSet<>();
        Set<Integer> constantIds = new HashSet<>();
        Set<String> constantNames = new HashSet<>();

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
                    || !objectIds.contains(item.objectId) || item.name == null) {
                throw new Exception("Некорректные категории в резервной копии.");
            }
        }
        for (ExpenseEntity item : expenses) {
            if (item.id <= 0 || !expenseIds.add(item.id)
                    || !categoryIds.contains(item.categoryId)) {
                throw new Exception("Некорректные расходы в резервной копии.");
            }
        }
        for (ExpenseFieldDefinitionEntity item : definitions) {
            if (item.id <= 0 || !definitionIds.add(item.id)
                    || !categoryIds.contains(item.categoryId)
                    || item.fieldKey == null || item.fieldKey.trim().isEmpty()) {
                throw new Exception("Некорректные определения полей в резервной копии.");
            }
        }
        for (ExpenseFieldValueEntity item : values) {
            if (!expenseIds.contains(item.expenseId)
                    || !definitionIds.contains(item.fieldDefinitionId)) {
                throw new Exception("Значение поля ссылается на отсутствующий расход или поле.");
            }
        }
        for (ConstantEntity item : constants) {
            if (item.id <= 0 || !constantIds.add(item.id)
                    || item.name == null || item.name.trim().isEmpty()
                    || !constantNames.add(item.name.trim().toLowerCase(java.util.Locale.ROOT))) {
                throw new Exception("Некорректные глобальные константы в резервной копии.");
            }
        }
    }

    private static JSONArray attachmentsToJson(
            Context context, List<ExpenseAttachmentEntity> items) throws Exception {
        JSONArray array = new JSONArray();
        for (ExpenseAttachmentEntity item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id);
            json.put("expenseId", item.expenseId);
            json.put("fileName", item.fileName);
            json.put("mimeType", item.mimeType);
            json.put("fileSize", item.fileSize);
            File file = AttachmentStorage.resolve(context, item.relativePath);
            if (!file.exists()) throw new Exception("Не найден файл вложения: " + item.fileName);
            try (FileInputStream input = new FileInputStream(file);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                json.put("content", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP));
            }
            array.put(json);
        }
        return array;
    }

    private static void restoreAttachments(
            Context context, AppDatabase database, JSONArray array) throws Exception {
        List<ExpenseAttachmentEntity> restored = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject json = array.getJSONObject(i);
            int expenseId = json.getInt("expenseId");
            String fileName = json.getString("fileName");
            String mimeType = json.getString("mimeType");
            byte[] bytes = Base64.decode(json.getString("content"), Base64.DEFAULT);
            String extension = "";
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0) extension = fileName.substring(dot).replaceAll("[^A-Za-z0-9.]", "");
            File file = new File(AttachmentStorage.directory(context),
                    java.util.UUID.randomUUID().toString() + extension);
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(bytes);
            }
            ExpenseAttachmentEntity item = new ExpenseAttachmentEntity(
                    expenseId, fileName, mimeType,
                    "expense_attachments/" + file.getName(), file.length());
            item.id = json.getInt("id");
            restored.add(item);
        }
        database.expenseAttachmentDao().insertAllForBackup(restored);
    }

    private static String readFile(Context context, Uri uri) throws Exception {
        try (InputStream input = context.getContentResolver().openInputStream(uri);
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
