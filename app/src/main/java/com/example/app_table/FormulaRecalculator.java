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
        Map<Integer, ExpenseEntity> expensesById = new HashMap<>();
        Map<Integer, List<ExpenseEntity>> childrenByParent = new HashMap<>();
        for (ExpenseEntity item : expenses) {
            expensesById.put(item.id, item);
            if (item.parentExpenseId != null) {
                childrenByParent.computeIfAbsent(item.parentExpenseId, k -> new ArrayList<>()).add(item);
            }
        }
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
        // Несколько проходов позволяют сначала вычислить формулы дочерних карточек,
        // а затем обновить формулы родителей и соседних карточек, зависящие от них.
        int passes = Math.min(Math.max(expenses.size(), 1), 12);
        for (int pass = 0; pass < passes; pass++) {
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

            // Полные пути: Родитель.Поле, Дочерняя карточка.Поле,
            // Дочерняя.Вложенная.Поле, а также поля соседних дочерних карточек.
            List<ExpenseEntity> directChildren = childrenByParent.get(expense.id);
            if (directChildren != null) for (ExpenseEntity child : directChildren) {
                addHierarchicalAliases(child, "", valuesByExpense, definitionsById,
                        expensesById, childrenByParent, valuesByAlias, new HashSet<Integer>());
            }
            ExpenseEntity ancestor = expense.parentExpenseId == null ? null : expensesById.get(expense.parentExpenseId);
            while (ancestor != null) {
                addHierarchicalAliases(ancestor, "", valuesByExpense, definitionsById,
                        expensesById, childrenByParent, valuesByAlias, new HashSet<Integer>());
                ancestor = ancestor.parentExpenseId == null ? null : expensesById.get(ancestor.parentExpenseId);
            }
            if (expense.parentExpenseId != null) {
                List<ExpenseEntity> siblings = childrenByParent.get(expense.parentExpenseId);
                if (siblings != null) for (ExpenseEntity sibling : siblings) {
                    if (sibling.id != expense.id) addHierarchicalAliases(sibling, "",
                            valuesByExpense, definitionsById, expensesById, childrenByParent,
                            valuesByAlias, new HashSet<Integer>());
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
        }

        if (!changed.isEmpty()) {
            database.expenseFieldValueDao().insertAll(changed);
        }
    }

    private static void addHierarchicalAliases(
            ExpenseEntity node, String prefix,
            Map<Integer, List<ExpenseFieldValueEntity>> valuesByExpense,
            Map<Integer, ExpenseFieldDefinitionEntity> definitionsById,
            Map<Integer, ExpenseEntity> expensesById,
            Map<Integer, List<ExpenseEntity>> childrenByParent,
            Map<String, ExpenseFieldValueEntity> aliases,
            Set<Integer> visited) {
        if (node == null || !visited.add(node.id)) return;
        String nodeName = node.title == null ? "" : node.title.trim();
        String path = prefix.isEmpty() ? nodeName : prefix + "." + nodeName;
        List<ExpenseFieldValueEntity> values = valuesByExpense.get(node.id);
        if (values != null) for (ExpenseFieldValueEntity value : values) {
            ExpenseFieldDefinitionEntity definition = definitionsById.get(value.fieldDefinitionId);
            if (definition == null) continue;
            if (definition.name != null && !path.isEmpty()) aliases.put(normalize(path + "." + definition.name), value);
            if (definition.fieldKey != null && !path.isEmpty()) aliases.put(normalize(path + "." + definition.fieldKey), value);
        }
        List<ExpenseEntity> children = childrenByParent.get(node.id);
        if (children != null) for (ExpenseEntity child : children) {
            addHierarchicalAliases(child, path, valuesByExpense, definitionsById,
                    expensesById, childrenByParent, aliases, visited);
        }
        visited.remove(node.id);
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

    /** Обновляет сегменты путей в формулах после переименования шаблона вложенной карточки. */
    public static void renameCardReferences(AppDatabase database, int categoryId,
                                            String oldName, String newName) {
        if (database == null || oldName == null || oldName.trim().isEmpty()
                || newName == null || newName.trim().isEmpty() || oldName.equals(newName)) return;
        List<ExpenseEntity> expenses = database.expenseDao().getByCategoryId(categoryId);
        List<ExpenseFieldValueEntity> changed = new ArrayList<>();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "(?<=\\[|\\.)" + java.util.regex.Pattern.quote(oldName) + "(?=\\.)",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        String replacement = java.util.regex.Matcher.quoteReplacement(newName);
        for (ExpenseEntity expense : expenses) {
            for (ExpenseFieldValueEntity value : database.expenseFieldValueDao().getByExpenseId(expense.id)) {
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
    /**
     * Распространяет формулу только между экземплярами одного и того же шаблона
     * карточки. Определения полей вложенных карточек общие для уровня, но формулы
     * индивидуальны для шаблона: «День» синхронизируется с «Днём» под другими
     * родителями и никогда не перезаписывает «Ночь».
     */
    public static void synchronizeFormulaAcrossTemplate(AppDatabase database,
                                                        int sourceExpenseId,
                                                        int fieldDefinitionId,
                                                        String expression) {
        if (database == null || expression == null || expression.trim().isEmpty()) return;
        ExpenseEntity source = database.expenseDao().getById(sourceExpenseId);
        if (source == null) return;

        List<ExpenseEntity> matchingExpenses;
        if (source.templateId > 0) {
            matchingExpenses = database.expenseDao().getByTemplateId(source.templateId);
        } else if (source.parentExpenseId == null) {
            matchingExpenses = database.expenseDao().getRootByCategoryId(source.categoryId);
        } else {
            // Защита для старых вложенных карточек без templateId:
            // в таком случае ограничиваем синхронизацию тем же уровнем и именем.
            matchingExpenses = new ArrayList<>();
            String sourceTitle = source.title == null ? "" : source.title.trim();
            for (ExpenseEntity candidate : getExpensesAtSameLevel(database, source)) {
                String candidateTitle = candidate.title == null ? "" : candidate.title.trim();
                if (sourceTitle.equalsIgnoreCase(candidateTitle)) matchingExpenses.add(candidate);
            }
        }
        if (matchingExpenses == null || matchingExpenses.isEmpty()) return;

        List<ExpenseFieldValueEntity> changed = new ArrayList<>();
        for (ExpenseEntity expense : matchingExpenses) {
            List<ExpenseFieldValueEntity> values =
                    database.expenseFieldValueDao().getByExpenseId(expense.id);
            ExpenseFieldValueEntity matching = null;
            for (ExpenseFieldValueEntity value : values) {
                if (value.fieldDefinitionId == fieldDefinitionId) {
                    matching = value;
                    break;
                }
            }
            if (matching == null) {
                matching = new ExpenseFieldValueEntity(
                        expense.id, fieldDefinitionId, "", expression, null);
            } else {
                matching.formulaExpression = expression;
            }
            changed.add(matching);
        }
        if (!changed.isEmpty()) database.expenseFieldValueDao().insertAll(changed);
    }

    /** Совместимость со старыми вызовами: синхронизация ограничивается исходной карточкой. */
    public static void synchronizeFormulaAcrossTemplate(AppDatabase database,
                                                        int fieldDefinitionId,
                                                        String expression) {
        if (database == null) return;
        List<ExpenseFieldValueEntity> values = database.expenseFieldValueDao().getAllForBackup();
        for (ExpenseFieldValueEntity value : values) {
            if (value.fieldDefinitionId == fieldDefinitionId
                    && value.formulaExpression != null
                    && value.formulaExpression.equals(expression)) {
                synchronizeFormulaAcrossTemplate(database, value.expenseId,
                        fieldDefinitionId, expression);
                return;
            }
        }
    }

    /** Старое имя оставлено для совместимости с другими местами проекта. */
    public static void synchronizeFormulaAcrossCategory(AppDatabase database, int categoryId,
                                                        int fieldDefinitionId, String expression) {
        synchronizeFormulaAcrossTemplate(database, fieldDefinitionId, expression);
    }

    /** Возвращает стабильный scope полей: корневой templateId либо отрицательную глубину. */
    public static int getFieldScopeId(AppDatabase database, ExpenseEntity expense) {
        if (database == null || expense == null) return 0;
        int depth = getDepth(database, expense);
        if (depth == 0) return expense.templateId;
        return -depth;
    }

    /** Все карточки категории на той же глубине, независимо от имени их шаблона. */
    public static List<ExpenseEntity> getExpensesAtSameLevel(AppDatabase database,
                                                              ExpenseEntity expense) {
        if (database == null || expense == null) return new ArrayList<>();
        int depth = getDepth(database, expense);
        return getExpensesAtDepth(database, expense.categoryId, depth);
    }

    private static List<ExpenseEntity> getExpensesAtDepth(AppDatabase database,
                                                           int categoryId, int targetDepth) {
        List<ExpenseEntity> result = new ArrayList<>();
        List<ExpenseEntity> all = database.expenseDao().getByCategoryId(categoryId);
        Map<Integer, ExpenseEntity> byId = new HashMap<>();
        for (ExpenseEntity item : all) byId.put(item.id, item);
        for (ExpenseEntity item : all) {
            int depth = 0;
            ExpenseEntity cursor = item;
            Set<Integer> visited = new HashSet<>();
            while (cursor != null && cursor.parentExpenseId != null
                    && visited.add(cursor.id)) {
                depth++;
                cursor = byId.get(cursor.parentExpenseId);
            }
            if (depth == targetDepth) result.add(item);
        }
        return result;
    }

    private static int getDepth(AppDatabase database, ExpenseEntity expense) {
        int depth = 0;
        ExpenseEntity cursor = expense;
        Set<Integer> visited = new HashSet<>();
        while (cursor != null && cursor.parentExpenseId != null
                && visited.add(cursor.id)) {
            depth++;
            cursor = database.expenseDao().getById(cursor.parentExpenseId);
        }
        return depth;
    }

    /**
     * Переводит ранее созданные поля вложенных шаблонов на общий scope уровня.
     * Если «День» и «Ночь» уже имели одноимённые поля, они объединяются в одно
     * определение, а сохранённые значения и формулы переносятся без потери.
     */
    public static void normalizeNestedFieldScopes(AppDatabase database, int categoryId) {
        if (database == null) return;
        List<ExpenseEntity> allExpenses = database.expenseDao().getByCategoryId(categoryId);
        if (allExpenses == null || allExpenses.isEmpty()) return;

        Map<Integer, Integer> depthByTemplate = new HashMap<>();
        Map<Integer, ExpenseEntity> expenseById = new HashMap<>();
        for (ExpenseEntity expense : allExpenses) expenseById.put(expense.id, expense);
        for (ExpenseEntity expense : allExpenses) {
            if (expense.templateId <= 0 || expense.parentExpenseId == null) continue;
            int depth = 0;
            ExpenseEntity cursor = expense;
            Set<Integer> visited = new HashSet<>();
            while (cursor != null && cursor.parentExpenseId != null
                    && visited.add(cursor.id)) {
                depth++;
                cursor = expenseById.get(cursor.parentExpenseId);
            }
            depthByTemplate.put(expense.templateId, depth);
        }

        List<ExpenseFieldDefinitionEntity> definitions =
                database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
        if (definitions == null || definitions.isEmpty()) return;

        Map<String, ExpenseFieldDefinitionEntity> canonicalByLevelAndName = new HashMap<>();
        Map<Integer, Integer> remap = new HashMap<>();
        List<ExpenseFieldDefinitionEntity> duplicates = new ArrayList<>();
        List<ExpenseFieldDefinitionEntity> toUpdate = new ArrayList<>();

        for (ExpenseFieldDefinitionEntity definition : definitions) {
            Integer depth = depthByTemplate.get(definition.templateId);
            if (depth == null || depth <= 0) continue;
            int scope = -depth;
            String normalizedName = normalize(definition.name);
            String key = scope + "|" + normalizedName;
            ExpenseFieldDefinitionEntity canonical = canonicalByLevelAndName.get(key);
            if (canonical == null) {
                canonicalByLevelAndName.put(key, definition);
                if (definition.templateId != scope) {
                    definition.templateId = scope;
                    toUpdate.add(definition);
                }
            } else {
                remap.put(definition.id, canonical.id);
                duplicates.add(definition);
                if (definition.isActive) canonical.isActive = true;
                if (canonical.unit == null && definition.unit != null) canonical.unit = definition.unit;
                if (canonical.options == null && definition.options != null) canonical.options = definition.options;
                if (toUpdate.contains(canonical)) {
                    // Уже ожидает обновления.
                } else if (canonical.templateId != scope) {
                    canonical.templateId = scope;
                    toUpdate.add(canonical);
                }
            }
        }

        for (ExpenseFieldDefinitionEntity definition : toUpdate) {
            database.expenseFieldDefinitionDao().update(definition);
        }
        if (!remap.isEmpty()) {
            // Переносим значения на канонические определения. При конфликте сохраняем
            // уже заполненное значение, но заменяем пустое значением из старого поля.
            Map<String, ExpenseFieldValueEntity> merged = new HashMap<>();
            List<ExpenseFieldValueEntity> allValues = database.expenseFieldValueDao().getAllForBackup();
            for (ExpenseFieldValueEntity value : allValues) {
                Integer canonicalId = remap.get(value.fieldDefinitionId);
                if (canonicalId == null) continue;
                String key = value.expenseId + "|" + canonicalId;
                ExpenseFieldValueEntity candidate = new ExpenseFieldValueEntity(
                        value.expenseId, canonicalId, value.value,
                        value.formulaExpression, value.getCalculatedValue());
                ExpenseFieldValueEntity previous = merged.get(key);
                if (previous == null || isEmpty(previous) && !isEmpty(candidate)) {
                    merged.put(key, candidate);
                }
            }
            if (!merged.isEmpty()) {
                database.expenseFieldValueDao().insertAll(new ArrayList<>(merged.values()));
            }
            for (ExpenseFieldDefinitionEntity duplicate : duplicates) {
                database.expenseFieldDefinitionDao().delete(duplicate);
            }
        }
    }

    private static boolean isEmpty(ExpenseFieldValueEntity value) {
        return value == null || ((value.value == null || value.value.trim().isEmpty())
                && (value.formulaExpression == null || value.formulaExpression.trim().isEmpty()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
