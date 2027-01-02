package com.example.app_table;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Пересчитывает формульные поля во всех расходах после изменения исходных данных. */
public final class FormulaRecalculator {

    private static final Pattern REFERENCE_PATTERN = Pattern.compile("\\[([^\\]]+)\\]");

    private FormulaRecalculator() {
    }

    /** Вызывать из фонового потока после сохранения расхода или изменения константы/поля. */
    public static void recalculateAll(AppDatabase database) {
        if (database == null) return;

        List<ExpenseEntity> expenses = database.expenseDao().getAllForBackup();
        List<ExpenseFieldDefinitionEntity> definitions =
                database.expenseFieldDefinitionDao().getAllForBackup();
        List<ExpenseFieldValueEntity> allValues =
                database.expenseFieldValueDao().getAllForBackup();
        List<ConstantEntity> constants = database.constantDao().getAll();

        Map<Integer, ExpenseFieldDefinitionEntity> definitionsById = new HashMap<>();
        for (ExpenseFieldDefinitionEntity definition : definitions) {
            definitionsById.put(definition.id, definition);
        }

        Map<Integer, List<ExpenseFieldValueEntity>> valuesByExpense = new HashMap<>();
        for (ExpenseFieldValueEntity value : allValues) {
            List<ExpenseFieldValueEntity> values = valuesByExpense.get(value.expenseId);
            if (values == null) {
                values = new ArrayList<>();
                valuesByExpense.put(value.expenseId, values);
            }
            values.add(value);
        }

        Map<String, String> constantValues = new HashMap<>();
        for (ConstantEntity constant : constants) {
            if (constant.name != null && constant.value != null) {
                constantValues.put(normalize(constant.name), constant.value);
            }
        }

        List<ExpenseFieldValueEntity> changed = new ArrayList<>();
        for (ExpenseEntity expense : expenses) {
            List<ExpenseFieldValueEntity> expenseValues = valuesByExpense.get(expense.id);
            if (expenseValues == null || expenseValues.isEmpty()) continue;

            Map<Integer, ExpenseFieldValueEntity> valuesByFieldId = new HashMap<>();
            Map<String, ExpenseFieldValueEntity> valuesByAlias = new HashMap<>();
            for (ExpenseFieldValueEntity value : expenseValues) {
                valuesByFieldId.put(value.fieldDefinitionId, value);
                ExpenseFieldDefinitionEntity definition = definitionsById.get(value.fieldDefinitionId);
                if (definition != null) {
                    if (definition.name != null) valuesByAlias.put(normalize(definition.name), value);
                    if (definition.fieldKey != null) valuesByAlias.put(normalize(definition.fieldKey), value);
                }
            }

            Map<Integer, String> resolved = new HashMap<>();
            Set<Integer> resolving = new HashSet<>();
            for (ExpenseFieldValueEntity value : expenseValues) {
                if (value.formulaExpression == null || value.formulaExpression.trim().isEmpty()) continue;
                try {
                    String result = resolveFormula(value, valuesByAlias,
                            constantValues, resolved, resolving);
                    value.value = result;
                    value.calculatedValue = result;
                } catch (IllegalArgumentException exception) {
                    // Не оставляем на экране устаревший результат: ошибка будет видна в карточке.
                    value.value = "Ошибка: " + exception.getMessage();
                    value.calculatedValue = null;
                }
                changed.add(value);
            }
        }

        if (!changed.isEmpty()) {
            database.expenseFieldValueDao().insertAll(changed);
        }
    }

    private static String resolveFormula(
            ExpenseFieldValueEntity value,
            Map<String, ExpenseFieldValueEntity> valuesByAlias,
            Map<String, String> constantValues,
            Map<Integer, String> resolved,
            Set<Integer> resolving
    ) {
        String cached = resolved.get(value.fieldDefinitionId);
        if (cached != null) return cached;
        if (!resolving.add(value.fieldDefinitionId)) {
            throw new IllegalArgumentException("обнаружен циклический вызов формул");
        }

        try {
            String expression = value.formulaExpression;
            Matcher matcher = REFERENCE_PATTERN.matcher(expression);
            Map<String, String> variables = new HashMap<>(constantValues);

            while (matcher.find()) {
                String reference = matcher.group(1).trim();
                String normalized = normalize(reference);
                ExpenseFieldValueEntity referencedField = valuesByAlias.get(normalized);
                String referencedValue;

                if (referencedField != null) {
                    if (referencedField.formulaExpression != null
                            && !referencedField.formulaExpression.trim().isEmpty()) {
                        referencedValue = resolveFormula(referencedField, valuesByAlias,
                                constantValues, resolved, resolving);
                    } else {
                        referencedValue = referencedField.value;
                    }
                } else {
                    referencedValue = constantValues.get(normalized);
                }

                if (referencedValue == null || referencedValue.trim().isEmpty()) {
                    throw new IllegalArgumentException("не найдено значение [" + reference + "]");
                }
                if (referencedValue.startsWith("Ошибка:")) {
                    throw new IllegalArgumentException("ошибка в зависимом поле [" + reference + "]");
                }
                variables.put(normalized, referencedValue);
            }

            String result = FormulaEvaluator.evaluate(expression, variables);
            resolved.put(value.fieldDefinitionId, result);
            return result;
        } finally {
            resolving.remove(value.fieldDefinitionId);
        }
    }

    /** Обновляет текстовые ссылки на переименованное поле во всех формулах категории. */
    public static void renameFieldReferences(AppDatabase database, int categoryId,
                                             String oldName, String newName) {
        if (database == null || oldName == null || oldName.trim().isEmpty()
                || newName == null || newName.trim().isEmpty()
                || oldName.equals(newName)) return;

        List<ExpenseEntity> expenses = database.expenseDao().getByCategoryId(categoryId);
        if (expenses == null || expenses.isEmpty()) return;
        List<ExpenseFieldValueEntity> changed = new ArrayList<>();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "\\[" + java.util.regex.Pattern.quote(oldName) + "\\]",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        String replacement = java.util.regex.Matcher.quoteReplacement("[" + newName + "]");
        for (ExpenseEntity expense : expenses) {
            List<ExpenseFieldValueEntity> values =
                    database.expenseFieldValueDao().getByExpenseId(expense.id);
            for (ExpenseFieldValueEntity value : values) {
                if (value.formulaExpression == null || value.formulaExpression.trim().isEmpty()) continue;
                String updated = pattern.matcher(value.formulaExpression).replaceAll(replacement);
                if (!updated.equals(value.formulaExpression)) {
                    value.formulaExpression = updated;
                    changed.add(value);
                }
            }
        }
        if (!changed.isEmpty()) database.expenseFieldValueDao().insertAll(changed);
    }

    /**
     * Формула поля является общей настройкой категории: после её изменения
     * обновляем выражение во всех карточках, где для этого поля уже была формула.
     * Ручные значения и пустые поля не перезаписываются.
     */
    public static void synchronizeFormulaAcrossCategory(AppDatabase database, int categoryId,
                                                        int fieldDefinitionId, String expression) {
        if (database == null || expression == null || expression.trim().isEmpty()) return;
        List<ExpenseEntity> expenses = database.expenseDao().getByCategoryId(categoryId);
        if (expenses == null || expenses.isEmpty()) return;
        List<ExpenseFieldValueEntity> changed = new ArrayList<>();
        for (ExpenseEntity expense : expenses) {
            List<ExpenseFieldValueEntity> values =
                    database.expenseFieldValueDao().getByExpenseId(expense.id);
            for (ExpenseFieldValueEntity value : values) {
                if (value.fieldDefinitionId == fieldDefinitionId
                        && value.formulaExpression != null
                        && !value.formulaExpression.trim().isEmpty()
                        && !expression.equals(value.formulaExpression)) {
                    value.formulaExpression = expression;
                    changed.add(value);
                }
            }
        }
        if (!changed.isEmpty()) database.expenseFieldValueDao().insertAll(changed);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
