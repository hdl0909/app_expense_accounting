
package com.example.app_table;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.File;
import android.app.DatePickerDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.PopupWindow;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.AdapterView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExpensesActivity extends AppCompatActivity {

    private static final int REQUEST_ATTACHMENTS = 7401;
    private static final int REQUEST_SAVE_ATTACHMENT = 7402;
    private int pendingAttachmentExpenseId = -1;
    private ExpenseAttachmentEntity pendingDownloadAttachment;

    private LinearLayout expensesContainer;
    private TextView emptyExpensesMessage;
    private TextView categoryNameTitle;

    private AppDatabase database;
    private ExecutorService databaseExecutor;

    private List<ExpenseEntity> expenses = new ArrayList<>();
    private final Map<Integer, List<String>> expenseValuesForDisplay = new HashMap<>();
    private final Map<Integer, List<ExpenseAttachmentEntity>> attachmentsForDisplay = new HashMap<>();
    private final Map<Integer, Map<Integer, String>> rawFieldValues = new HashMap<>();
    private final Map<Integer, ExpenseFieldDefinitionEntity> filterFieldDefinitions = new HashMap<>();
    private String searchQuery = "";
    private static class FilterRule {
        int fieldId;
        String condition;
        String value1 = "";
        String value2 = "";
        FilterRule(int fieldId, String condition, String value1, String value2) {
            this.fieldId = fieldId; this.condition = condition;
            this.value1 = value1 == null ? "" : value1;
            this.value2 = value2 == null ? "" : value2;
        }
    }
    private final List<FilterRule> filterRules = new ArrayList<>();
    private String sortMode = "date_desc";
    private boolean filtersActive = false;

    private Button hideAllExpensesButton;
    private boolean allExpensesHidden = false;

    private int categoryId;
    private String categoryName;

    private final int colorAccent = Color.rgb(37, 99, 235);
    private final int colorText = Color.rgb(32, 33, 36);
    private final int colorSecondary = Color.rgb(119, 119, 119);
    private final int colorDanger = Color.rgb(220, 53, 69);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_expenses);

        View root = findViewById(R.id.expensesRoot);

        int initialLeft = root.getPaddingLeft();
        int initialTop = root.getPaddingTop();
        int initialRight = root.getPaddingRight();
        int initialBottom = root.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {

            Insets systemBars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
            );

            view.setPadding(
                    initialLeft + systemBars.left,
                    initialTop + systemBars.top,
                    initialRight + systemBars.right,
                    initialBottom + systemBars.bottom
            );

            return windowInsets;
        });

        categoryNameTitle = findViewById(R.id.categoryNameTitle);
        expensesContainer = findViewById(R.id.expensesContainer);
        emptyExpensesMessage = findViewById(R.id.emptyExpensesMessage);

        database = DatabaseClient.getInstance(this).getDatabase();
        databaseExecutor = Executors.newSingleThreadExecutor();

        categoryId = getIntent().getIntExtra("categoryId", -1);
        categoryName = getIntent().getStringExtra("categoryName");

        if (categoryId == -1) {
            Toast.makeText(this, "Не удалось определить категорию",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        if (categoryName != null) {
            categoryNameTitle.setText(categoryName);
        }

        Button addExpenseButton = findViewById(R.id.addExpenseButton);

        addExpenseButton.setOnClickListener(v ->
                showExpenseDialog(null)
        );

        // Кнопка управления общими константами во вкладке «Расходы».
        Button manageConstantsButton = findViewById(R.id.manageConstantsButton);
        if (manageConstantsButton != null) {
            manageConstantsButton.setOnClickListener(v -> showConstantsDialog());
        }

        hideAllExpensesButton = findViewById(R.id.hideAllExpensesButton);
        if (hideAllExpensesButton != null) {
            hideAllExpensesButton.setOnClickListener(v -> {
                allExpensesHidden = !allExpensesHidden;
                hideAllExpensesButton.setText(
                        allExpensesHidden ? "Показать расходы" : "Скрыть расходы"
                );
                updateExpensesList();
            });
        }

        loadExpenses();
    }

    // Загрузка расходов, пользовательских значений и вложений выполняется в фоне.
    private void loadExpenses() {
        databaseExecutor.execute(() -> {
            List<ExpenseEntity> loaded = database.expenseDao().getByCategoryId(categoryId);
            List<ExpenseFieldDefinitionEntity> definitions =
                    database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
            Map<Integer, ExpenseFieldDefinitionEntity> definitionMap = new HashMap<>();
            for (ExpenseFieldDefinitionEntity definition : definitions) {
                definitionMap.put(definition.id, definition);
            }

            Map<Integer, List<String>> display = new HashMap<>();
            Map<Integer, Map<Integer, String>> valuesByExpense = new HashMap<>();
            Map<Integer, List<ExpenseAttachmentEntity>> loadedAttachments = new HashMap<>();

            for (ExpenseEntity expense : loaded) {
                List<ExpenseFieldValueEntity> values =
                        database.expenseFieldValueDao().getByExpenseId(expense.id);
                List<String> displayLines = new ArrayList<>();
                Map<Integer, String> rawValues = new HashMap<>();
                for (ExpenseFieldValueEntity value : values) {
                    ExpenseFieldDefinitionEntity definition =
                            definitionMap.get(value.fieldDefinitionId);
                    String effectiveValue = value.value;
                    if (value.formulaExpression != null && !value.formulaExpression.trim().isEmpty()) {
                        effectiveValue = value.getCalculatedValue();
                    } else if (effectiveValue == null || effectiveValue.trim().isEmpty()) {
                        effectiveValue = value.getCalculatedValue();
                    }
                    if (effectiveValue != null) {
                        rawValues.put(value.fieldDefinitionId, effectiveValue);
                    }
                    if (definition != null && effectiveValue != null
                            && !effectiveValue.trim().isEmpty()) {
                        String suffix = definition.unit == null || definition.unit.trim().isEmpty()
                                ? "" : " " + definition.unit;
                        displayLines.add(definition.name + ": " + effectiveValue + suffix);
                    }
                }
                display.put(expense.id, displayLines);
                valuesByExpense.put(expense.id, rawValues);
                loadedAttachments.put(expense.id,
                        database.expenseAttachmentDao().getByExpenseId(expense.id));
            }

            runOnUiThread(() -> {
                expenses.clear();
                expenses.addAll(loaded);
                expenseValuesForDisplay.clear();
                expenseValuesForDisplay.putAll(display);
                rawFieldValues.clear();
                rawFieldValues.putAll(valuesByExpense);
                filterFieldDefinitions.clear();
                filterFieldDefinitions.putAll(definitionMap);
                attachmentsForDisplay.clear();
                attachmentsForDisplay.putAll(loadedAttachments);
                updateExpensesList();
            });
        });
    }

    private static class FieldInput {
        ExpenseFieldDefinitionEntity definition;
        EditText input;
        Button dateButton;
        Calendar selectedDate;
        TextView formulaResultView;
        TextView headingLabel;
        TextView formulaModeView;
        PopupWindow autocompletePopup;
        String formulaExpression;
        String calculatedValue;
    }

    // Форма расхода состоит только из пользовательских полей категории.
    private void showExpenseDialog(ExpenseEntity existingExpense) {
        boolean editing = existingExpense != null;
        databaseExecutor.execute(() -> {
            List<ExpenseFieldDefinitionEntity> definitions =
                    database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
            List<ExpenseFieldValueEntity> oldValues;
            if (editing) {
                oldValues = database.expenseFieldValueDao().getByExpenseId(existingExpense.id);
            } else {
                // Для новой карточки переносим только формулы из последней карточки
                // этой категории. Обычные значения намеренно не копируются.
                oldValues = getFormulaTemplatesFromPreviousExpense();
            }
            Map<Integer, ExpenseFieldValueEntity> values = new HashMap<>();
            for (ExpenseFieldValueEntity value : oldValues) {
                values.put(value.fieldDefinitionId, value);
            }
            List<ConstantEntity> constants = database.constantDao().getAll();
            runOnUiThread(() -> buildExpenseDialog(existingExpense, definitions, values, constants));
        });
    }


    /**
     * Возвращает только формульные значения из последней созданной карточки
     * текущей категории. Значения полей, введённые вручную, не переносятся.
     */
    private List<ExpenseFieldValueEntity> getFormulaTemplatesFromPreviousExpense() {
        List<ExpenseEntity> categoryExpenses = database.expenseDao().getByCategoryId(categoryId);
        if (categoryExpenses == null || categoryExpenses.isEmpty()) {
            return new ArrayList<>();
        }

        ExpenseEntity latestExpense = null;
        for (ExpenseEntity expense : categoryExpenses) {
            if (expense == null) continue;
            if (latestExpense == null
                    || expense.date > latestExpense.date
                    || (expense.date == latestExpense.date && expense.id > latestExpense.id)) {
                latestExpense = expense;
            }
        }

        if (latestExpense == null) return new ArrayList<>();

        List<ExpenseFieldValueEntity> previousValues =
                database.expenseFieldValueDao().getByExpenseId(latestExpense.id);
        List<ExpenseFieldValueEntity> formulaTemplates = new ArrayList<>();
        for (ExpenseFieldValueEntity value : previousValues) {
            if (value.formulaExpression != null
                    && !value.formulaExpression.trim().isEmpty()) {
                // Копируем выражение и последний результат, но не обычные значения.
                formulaTemplates.add(new ExpenseFieldValueEntity(
                        0, value.fieldDefinitionId, value.value,
                        value.formulaExpression, value.calculatedValue));
            }
        }
        return formulaTemplates;
    }

    private void buildExpenseDialog(ExpenseEntity existingExpense,
                                    List<ExpenseFieldDefinitionEntity> definitions,
                                    Map<Integer, ExpenseFieldValueEntity> oldValues,
                                    List<ConstantEntity> constants) {
        boolean editing = existingExpense != null;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(8));

        ScrollView scroll = new ScrollView(this);
        LinearLayout fieldsContainer = new LinearLayout(this);
        fieldsContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(fieldsContainer);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));

        List<FieldInput> fieldInputs = new ArrayList<>();
        // Если пользовательских полей нет, область остается пустой.
        if (definitions != null && !definitions.isEmpty()) {
            for (ExpenseFieldDefinitionEntity definition : definitions) {
                addFieldInput(fieldsContainer, fieldInputs, definition,
                        oldValues.get(definition.id), constants);
            }
        }

        // Комментарий к расходу — отдельное необязательное поле, не пользовательское поле категории.
        TextView commentLabel = new TextView(this);
        commentLabel.setText("Комментарий (необязательно)");
        commentLabel.setTextColor(colorText);
        commentLabel.setTextSize(14);
        commentLabel.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams commentLabelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        commentLabelParams.topMargin = dp(8);
        content.addView(commentLabel, commentLabelParams);

        EditText commentInput = new EditText(this);
        commentInput.setHint("Введите комментарий");
        commentInput.setSingleLine(false);
        commentInput.setMinLines(2);
        commentInput.setMaxLines(4);
        commentInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        if (editing && existingExpense.description != null) {
            commentInput.setText(existingExpense.description);
        }
        content.addView(commentInput);

        Button addFieldButton = new Button(this);
        addFieldButton.setText("+ Добавить поле");
        addFieldButton.setAllCaps(false);
        addFieldButton.setTextColor(colorAccent);
        content.addView(addFieldButton);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(editing ? "Редактировать запись" : "Новый расход")
                .setView(content)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null)
                .create();

        addFieldButton.setOnClickListener(v -> showCreateFieldDialog(definitions,
                fieldsContainer, fieldInputs, constants));

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    List<ExpenseFieldValueEntity> valuesToSave = new ArrayList<>();
                    Map<String, String> resolvedValues = buildFormulaVariables(fieldInputs, constants, null);
                    for (FieldInput field : fieldInputs) {
                        String value;
                        String formula = null;
                        String calculated = null;
                        if ("DATE".equals(field.definition.fieldType)) {
                            value = field.selectedDate == null ? ""
                                    : new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
                                    .format(field.selectedDate.getTime());
                        } else {
                            value = field.input.getText().toString().trim();
                            if (value.startsWith("=")) {
                                formula = value;
                                try {
                                    calculated = FormulaEvaluator.evaluate(formula,
                                            buildFormulaVariables(fieldInputs, constants, field));
                                    value = calculated;
                                    field.calculatedValue = calculated;
                                    field.formulaExpression = formula;
                                    resolvedValues.put(normalizeReference(field.definition.name), calculated);
                                    resolvedValues.put(normalizeReference(field.definition.fieldKey), calculated);
                                    if (field.formulaResultView != null) {
                                        field.formulaResultView.setText("Результат: " + calculated);
                                        field.formulaResultView.setVisibility(View.VISIBLE);
                                    }
                                } catch (IllegalArgumentException ex) {
                                    field.input.setError(ex.getMessage());
                                    Toast.makeText(this, "Ошибка в поле «" + field.definition.name + "»: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                                    return;
                                }
                            }
                        }
                        if (!value.isEmpty()) {
                            valuesToSave.add(new ExpenseFieldValueEntity(
                                    editing ? existingExpense.id : 0,
                                    field.definition.id, value, formula, calculated));
                        }
                    }
                    ExpenseEntity expense = editing ? existingExpense
                            : new ExpenseEntity(categoryId, 0L, System.currentTimeMillis(), null);
                    expense.amount = 0L;
                    expense.date = System.currentTimeMillis();
                    String comment = commentInput.getText().toString().trim();
                    expense.description = comment.isEmpty() ? null : comment;
                    databaseExecutor.execute(() -> {
                        int expenseId;
                        if (editing) {
                            database.expenseDao().update(expense);
                            expenseId = expense.id;
                        } else {
                            expenseId = (int) database.expenseDao().insert(expense);
                        }
                        database.expenseFieldValueDao().deleteByExpenseId(expenseId);
                        List<ExpenseFieldValueEntity> finalValues = new ArrayList<>();
                        for (ExpenseFieldValueEntity value : valuesToSave) {
                            finalValues.add(new ExpenseFieldValueEntity(
                                    expenseId, value.fieldDefinitionId, value.value,
                                    value.formulaExpression, value.calculatedValue));
                        }
                        if (!finalValues.isEmpty()) database.expenseFieldValueDao().insertAll(finalValues);
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            dialog.dismiss();
                            loadExpenses();
                        });
                    });
                }));
        dialog.show();
    }

    private void addFieldInput(LinearLayout container, List<FieldInput> inputs,
                               ExpenseFieldDefinitionEntity definition,
                               ExpenseFieldValueEntity savedValue,
                               List<ConstantEntity> constants) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(247, 249, 252));
        bg.setCornerRadius(dp(10));
        block.setBackground(bg);
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blockParams.bottomMargin = dp(8);
        container.addView(block, blockParams);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView label = new TextView(this);
        boolean isDateField = "DATE".equals(definition.fieldType);
        label.setText(definition.name + (isDateField || definition.unit == null || definition.unit.trim().isEmpty()
                ? "" : " (" + definition.unit + ")"));
        label.setTextColor(colorText);
        label.setTextSize(15);
        label.setTypeface(null, Typeface.BOLD);
        heading.addView(label, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button editField = new Button(this);
        editField.setText("Изменить");
        editField.setAllCaps(false);
        editField.setTextSize(10);
        editField.setTextColor(colorAccent);
        editField.setMinHeight(0);
        editField.setMinimumHeight(0);
        editField.setMinWidth(0);
        editField.setMinimumWidth(0);
        editField.setPadding(dp(5), 0, dp(5), 0);
        heading.addView(editField, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)));
        Button remove = new Button(this);
        remove.setText("Удалить");
        remove.setAllCaps(false);
        remove.setTextSize(10);
        remove.setTextColor(colorDanger);
        remove.setMinHeight(0);
        remove.setMinimumHeight(0);
        remove.setMinWidth(0);
        remove.setMinimumWidth(0);
        remove.setPadding(dp(5), 0, dp(5), 0);
        heading.addView(remove, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)));
        block.addView(heading);

        FieldInput field = new FieldInput();
        field.definition = definition;
        field.headingLabel = label;
        editField.setOnClickListener(v -> showEditFieldDialog(definition, label, inputs));
        if ("DATE".equals(definition.fieldType)) {
            Button date = new Button(this);
            date.setAllCaps(false);
            date.setTextSize(14);
            date.setTextColor(colorAccent);

            // Дата необязательна: до выбора календаря значение пустое.
            Calendar selectedDate = null;
            SimpleDateFormat dateFormat =
                    new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
            String savedText = savedValue == null ? null : savedValue.value;
            if (savedText != null && !savedText.trim().isEmpty()) {
                try {
                    Date parsedDate = dateFormat.parse(savedText);
                    if (parsedDate != null) {
                        selectedDate = Calendar.getInstance();
                        selectedDate.setTime(parsedDate);
                    }
                } catch (Exception ignored) {
                    // Некорректное старое значение оставляем пустым.
                }
            }

            field.dateButton = date;
            field.selectedDate = selectedDate;
            date.setText(selectedDate == null ? "Выбрать дату (необязательно)"
                    : dateFormat.format(selectedDate.getTime()));
            date.setOnClickListener(v -> {
                Calendar initial = field.selectedDate == null
                        ? Calendar.getInstance() : field.selectedDate;
                DatePickerDialog datePickerDialog = new DatePickerDialog(
                        this,
                        (picker, year, month, dayOfMonth) -> {
                            Calendar chosen = Calendar.getInstance();
                            chosen.set(year, month, dayOfMonth, 12, 0, 0);
                            chosen.set(Calendar.MILLISECOND, 0);
                            field.selectedDate = chosen;
                            date.setText(dateFormat.format(chosen.getTime()));
                        },
                        initial.get(Calendar.YEAR),
                        initial.get(Calendar.MONTH),
                        initial.get(Calendar.DAY_OF_MONTH)
                );
                datePickerDialog.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Очистить",
                        (picker, which) -> {
                            field.selectedDate = null;
                            date.setText("Выбрать дату (необязательно)");
                        });
                datePickerDialog.show();
            });
            block.addView(date);
        } else {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint("Значение или формула");
            // Текстовая клавиатура нужна и числовым полям, чтобы можно было вводить знак '='.
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            if (savedValue != null) {
                field.formulaExpression = savedValue.formulaExpression;
                field.calculatedValue = savedValue.calculatedValue;
                input.setText(savedValue.formulaExpression != null
                        ? savedValue.formulaExpression : savedValue.value);
            }
            field.input = input;
            block.addView(input);

            LinearLayout hintRow = new LinearLayout(this);
            hintRow.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
            TextView hintButton = new TextView(this);
            hintButton.setText("ⓘ Как вводить формулу");
            hintButton.setTextColor(colorSecondary);
            hintButton.setTextSize(11);
            hintButton.setPadding(dp(6), dp(3), dp(2), dp(3));
            hintRow.addView(hintButton);
            block.addView(hintRow);
            hintButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Ввод формул")
                    .setMessage("Начните значение со знака =. Для подстановки поля или константы введите [ и выберите вариант из списка.\n\nПример: = [Количество] * [Тариф]\n\nПоддерживаются +, -, *, / и скобки.")
                    .setPositiveButton("Понятно", null)
                    .show());

            TextView formulaMode = new TextView(this);
            formulaMode.setText("РЕЖИМ ФОРМУЛЫ · введите [ для выбора поля или константы");
            formulaMode.setTextColor(colorAccent);
            formulaMode.setTextSize(12);
            formulaMode.setVisibility(View.GONE);
            LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            modeParams.topMargin = dp(3);
            block.addView(formulaMode, modeParams);
            field.formulaModeView = formulaMode;

            attachFormulaAutocomplete(input, field, inputs, constants);

            TextView resultView = new TextView(this);
            resultView.setTextColor(Color.rgb(35, 125, 75));
            resultView.setTextSize(13);
            resultView.setVisibility(View.GONE);
            field.formulaResultView = resultView;
            block.addView(resultView);
            if (field.formulaExpression != null && field.calculatedValue != null) {
                resultView.setText("Результат: " + field.calculatedValue);
                resultView.setVisibility(View.VISIBLE);
            }

            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    boolean formulaMode = s.length() > 0 && s.charAt(0) == '=';
                    field.formulaModeView.setVisibility(formulaMode ? View.VISIBLE : View.GONE);
                    if (!formulaMode && field.autocompletePopup != null
                            && field.autocompletePopup.isShowing()) {
                        field.autocompletePopup.dismiss();
                    }
                    if (formulaMode) {
                        bg.setColor(Color.rgb(239, 245, 255));
                        input.setTextColor(colorAccent);
                        input.setTypeface(null, Typeface.BOLD);
                    } else {
                        bg.setColor(Color.rgb(247, 249, 252));
                        input.setTextColor(colorText);
                        input.setTypeface(null, Typeface.NORMAL);
                        field.formulaExpression = null;
                        field.calculatedValue = null;
                        resultView.setVisibility(View.GONE);
                    }
                }
                @Override public void afterTextChanged(Editable s) { }
            });
            // Восстановить подсветку для ранее сохранённой формулы.
            if (input.getText().toString().startsWith("=")) {
                formulaMode.setVisibility(View.VISIBLE);
                input.setTextColor(colorAccent);
                input.setTypeface(null, Typeface.BOLD);
            }

            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setOnEditorActionListener((v, actionId, event) -> {
                String entered = input.getText().toString().trim();
                if (actionId == EditorInfo.IME_ACTION_DONE && entered.startsWith("=")) {
                    try {
                        String result = FormulaEvaluator.evaluate(entered,
                                buildFormulaVariables(inputs, constants, field));
                        field.formulaExpression = entered;
                        field.calculatedValue = result;
                        resultView.setText("Результат: " + result);
                        resultView.setVisibility(View.VISIBLE);
                        input.setError(null);
                    } catch (IllegalArgumentException ex) {
                        input.setError(ex.getMessage());
                        resultView.setVisibility(View.GONE);
                    }
                    return true;
                }
                return false;
            });
        }
        inputs.add(field);
        remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Удалить поле из формы?")
                .setMessage("Это поле является общим для всей категории. Если удалить его, оно исчезнет во всех карточках этой категории, а также перестанет отображаться в фильтрах и формулах. Удалить поле?")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (d, which) -> {
                    databaseExecutor.execute(() -> {
                        database.expenseFieldDefinitionDao().deactivate(definition.id);
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            inputs.remove(field);
                            container.removeView(block);
                        });
                    });
                }).show());
    }

    private void attachFormulaAutocomplete(EditText input, FieldInput currentField,
                                            List<FieldInput> inputs,
                                            List<ConstantEntity> constants) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (s.length() == 0 || s.charAt(0) != '=') {
                    dismissFormulaAutocomplete(currentField);
                    return;
                }
                int cursor = Math.max(0, input.getSelectionStart());
                String text = s.subSequence(0, Math.min(cursor, s.length())).toString();
                int opening = text.lastIndexOf('[');
                if (opening < 0 || text.substring(opening).contains("]")) {
                    dismissFormulaAutocomplete(currentField);
                    return;
                }
                String query = text.substring(opening + 1).trim().toLowerCase(Locale.ROOT);
                showFormulaAutocomplete(input, currentField, inputs, constants, opening, query);
            }

            @Override public void afterTextChanged(Editable editable) { }
        });
    }

    private void showFormulaAutocomplete(EditText input, FieldInput currentField,
                                         List<FieldInput> inputs,
                                         List<ConstantEntity> constants,
                                         int openingBracket, String query) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackgroundColor(Color.WHITE);

        int count = 0;
        for (FieldInput candidate : inputs) {
            if (candidate == currentField || candidate.input == null
                    || !"NUMBER".equals(candidate.definition.fieldType)) continue;
            String name = candidate.definition.name;
            if (name == null || !name.toLowerCase(Locale.ROOT).contains(query)) continue;
            addAutocompleteItem(list, input, currentField, name, openingBracket);
            count++;
        }
        if (constants != null) {
            for (ConstantEntity constant : constants) {
                if (constant.name == null || !constant.name.toLowerCase(Locale.ROOT).contains(query)) continue;
                addAutocompleteItem(list, input, currentField, constant.name, openingBracket);
                count++;
            }
        }

        if (count == 0) {
            dismissFormulaAutocomplete(currentField);
            return;
        }

        if (currentField.autocompletePopup == null) {
            currentField.autocompletePopup = new PopupWindow(this);
            currentField.autocompletePopup.setFocusable(false);
            currentField.autocompletePopup.setOutsideTouchable(true);
            currentField.autocompletePopup.setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.WHITE));
            currentField.autocompletePopup.setElevation(dp(6));
            currentField.autocompletePopup.setWidth(Math.max(input.getWidth(), dp(220)));
            currentField.autocompletePopup.setHeight(LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        currentField.autocompletePopup.setContentView(list);
        currentField.autocompletePopup.setWidth(Math.max(input.getWidth(), dp(220)));
        if (currentField.autocompletePopup.isShowing()) {
            currentField.autocompletePopup.update(input, 0, 0,
                    Math.max(input.getWidth(), dp(220)), dp(Math.min(count, 5) * 44));
        } else if (input.hasFocus()) {
            currentField.autocompletePopup.setHeight(dp(Math.min(count, 5) * 44));
            currentField.autocompletePopup.showAsDropDown(input);
        }
    }

    private void addAutocompleteItem(LinearLayout list, EditText input,
                                     FieldInput currentField, String name,
                                     int openingBracket) {
        TextView item = new TextView(this);
        item.setText(name);
        item.setTextColor(colorText);
        item.setTextSize(14);
        item.setGravity(android.view.Gravity.CENTER_VERTICAL);
        item.setPadding(dp(12), 0, dp(12), 0);
        list.addView(item, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        item.setOnClickListener(v -> {
            Editable editable = input.getText();
            int cursor = Math.max(0, input.getSelectionStart());
            int end = Math.min(cursor, editable.length());
            int start = Math.max(0, Math.min(openingBracket, end));
            editable.replace(start, end, "[" + name + "]");
            input.setSelection(Math.min(start + name.length() + 2, input.length()));
            dismissFormulaAutocomplete(currentField);
            input.requestFocus();
        });
    }

    private void dismissFormulaAutocomplete(FieldInput field) {
        if (field.autocompletePopup != null && field.autocompletePopup.isShowing()) {
            field.autocompletePopup.dismiss();
        }
    }

    private void showEditFieldDialog(ExpenseFieldDefinitionEntity definition, TextView headingLabel,
                                     List<FieldInput> inputs) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);

        EditText nameInput = new EditText(this);
        nameInput.setHint("Название поля");
        nameInput.setText(definition.name);
        form.addView(nameInput);

        Spinner typeSpinner = new Spinner(this);
        String[] typeLabels = {"Текст", "Число", "Дата"};
        typeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, typeLabels));
        int selectedType = "NUMBER".equals(definition.fieldType) ? 1
                : "DATE".equals(definition.fieldType) ? 2 : 0;
        typeSpinner.setSelection(selectedType);
        form.addView(typeSpinner);

        EditText unitInput = new EditText(this);
        unitInput.setHint("Единица измерения (необязательно)");
        unitInput.setText(definition.unit == null ? "" : definition.unit);
        form.addView(unitInput);
        typeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) {
                unitInput.setVisibility(position == 2 ? View.GONE : View.VISIBLE);
                if (position == 2) unitInput.setText("");
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        AlertDialog editDialog = new AlertDialog.Builder(this)
                .setTitle("Редактировать поле")
                .setView(form)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null)
                .create();
        editDialog.setOnShowListener(ignored -> editDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String newName = nameInput.getText().toString().trim();
                    if (newName.isEmpty()) {
                        nameInput.setError("Введите название");
                        return;
                    }
                    String oldType = definition.fieldType;
                    definition.name = newName;
                    int typePosition = typeSpinner.getSelectedItemPosition();
                    definition.fieldType = typePosition == 1 ? "NUMBER"
                            : typePosition == 2 ? "DATE" : "TEXT";
                    String unit = unitInput.getText().toString().trim();
                    definition.unit = "DATE".equals(definition.fieldType) || unit.isEmpty() ? null : unit;
                    databaseExecutor.execute(() -> {
                        database.expenseFieldDefinitionDao().update(definition);
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            headingLabel.setText(definition.name + ("DATE".equals(definition.fieldType)
                                    || definition.unit == null || definition.unit.trim().isEmpty()
                                    ? "" : " (" + definition.unit + ")"));
                            if (!oldType.equals(definition.fieldType)) {
                                Toast.makeText(this,
                                        "Тип поля сохранён. Новый тип будет применён при следующем открытии формы расхода.",
                                        Toast.LENGTH_LONG).show();
                            }
                            editDialog.dismiss();
                        });
                    });
                }));
        editDialog.show();
    }

    private String normalizeReference(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private Map<String, String> buildFormulaVariables(List<FieldInput> inputs,
                                                       List<ConstantEntity> constants,
                                                       FieldInput excluded) {
        Map<String, String> variables = new HashMap<>();
        if (constants != null) {
            for (ConstantEntity constant : constants) {
                if (constant.name != null && constant.value != null) {
                    variables.put(normalizeReference(constant.name), constant.value);
                }
            }
        }
        for (FieldInput item : inputs) {
            if (item == excluded || item.input == null) continue;
            String raw = item.input.getText().toString().trim();
            String value = item.calculatedValue != null && raw.startsWith("=")
                    ? item.calculatedValue : raw;
            if (!value.isEmpty() && !value.startsWith("=")) {
                variables.put(normalizeReference(item.definition.name), value);
                variables.put(normalizeReference(item.definition.fieldKey), value);
            }
        }
        return variables;
    }

    private void showCreateFieldDialog(List<ExpenseFieldDefinitionEntity> definitions,
                                       LinearLayout fieldsContainer,
                                       List<FieldInput> inputs,
                                       List<ConstantEntity> constants) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText nameInput = new EditText(this);
        nameInput.setHint("Название поля");
        form.addView(nameInput);
        Spinner typeSpinner = new Spinner(this);
        String[] types = {"Текст", "Число", "Дата"};
        typeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, types));
        form.addView(typeSpinner);
        EditText unitInput = new EditText(this);
        unitInput.setHint("Единица измерения (необязательно)");
        form.addView(unitInput);
        typeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                boolean dateSelected = position == 2;
                unitInput.setVisibility(dateSelected ? View.GONE : View.VISIBLE);
                if (dateSelected) unitInput.setText("");
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        AlertDialog createDialog = new AlertDialog.Builder(this)
                .setTitle("Новое поле")
                .setView(form)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Добавить", null)
                .create();
        createDialog.setOnShowListener(d -> createDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) { nameInput.setError("Введите название"); return; }
                    String type = typeSpinner.getSelectedItemPosition() == 1 ? "NUMBER"
                            : typeSpinner.getSelectedItemPosition() == 2 ? "DATE" : "TEXT";
                    String unit = "DATE".equals(type) ? "" : unitInput.getText().toString().trim();
                    String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-zа-я0-9]+", "_")
                            + "_" + UUID.randomUUID().toString().substring(0, 8);
                    ExpenseFieldDefinitionEntity definition = new ExpenseFieldDefinitionEntity(
                            categoryId, name, key, type, unit.isEmpty() ? null : unit,
                            false, definitions.size());
                    databaseExecutor.execute(() -> {
                        definition.id = (int) database.expenseFieldDefinitionDao().insert(definition);
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            definitions.add(definition);
                            addFieldInput(fieldsContainer, inputs, definition, null, constants);
                            createDialog.dismiss();
                        });
                    });
                }));
        createDialog.show();
    }

    // Установка даты на кнопку
    private void setDateButtonText(Button button, Calendar calendar) {

        SimpleDateFormat dateFormat =
                new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

        button.setText(dateFormat.format(calendar.getTime()));
    }


    private LinearLayout buildFilterToolbar() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE); bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.rgb(226, 231, 239)); panel.setBackground(bg);

        EditText search = new EditText(this);
        search.setSingleLine(true); search.setTextSize(14);
        search.setHint("Поиск по комментариям и значениям полей");
        search.setText(searchQuery);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        panel.addView(search, new LinearLayout.LayoutParams(-1, dp(46)));
        search.setOnEditorActionListener((v, actionId, event) -> {
            searchQuery = search.getText().toString().trim(); updateExpensesList(); return true;
        });

        TextView filterTitle = new TextView(this);
        filterTitle.setText("Фильтры"); filterTitle.setTextSize(14);
        filterTitle.setTypeface(null, Typeface.BOLD); filterTitle.setTextColor(colorText);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(8); panel.addView(filterTitle, titleParams);

        for (int i = 0; i < filterRules.size(); i++) {
            final int index = i; FilterRule rule = filterRules.get(i);
            ExpenseFieldDefinitionEntity def = filterFieldDefinitions.get(rule.fieldId);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            TextView description = new TextView(this); description.setTextSize(12);
            description.setTextColor(colorText);
            description.setText((def == null ? "Поле удалено" : def.name) + " · " + conditionLabel(rule));
            row.addView(description, new LinearLayout.LayoutParams(0, dp(42), 1));
            Button edit = new Button(this); edit.setText("Изменить"); edit.setAllCaps(false); edit.setTextSize(11);
            row.addView(edit); edit.setOnClickListener(v -> showFilterRuleDialog(index));
            Button remove = new Button(this); remove.setText("×"); remove.setAllCaps(false);
            row.addView(remove); remove.setOnClickListener(v -> { filterRules.remove(index); updateExpensesList(); });
            panel.addView(row);
        }

        LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL);
        Button add = new Button(this); add.setText("+ Добавить фильтр"); add.setAllCaps(false);
        actions.addView(add, new LinearLayout.LayoutParams(0, dp(44), 1));
        add.setOnClickListener(v -> showFilterRuleDialog(-1));
        Button sort = new Button(this); sort.setText("Сортировка"); sort.setAllCaps(false);
        actions.addView(sort, new LinearLayout.LayoutParams(0, dp(44), 1));
        sort.setOnClickListener(v -> showSortDialog());
        Button reset = new Button(this); reset.setText("Сбросить всё"); reset.setAllCaps(false);
        actions.addView(reset, new LinearLayout.LayoutParams(0, dp(44), 1));
        reset.setOnClickListener(v -> { searchQuery = ""; filterRules.clear(); sortMode = ""; updateExpensesList(); });
        panel.addView(actions);
        TextView status = new TextView(this); status.setTextSize(11); status.setTextColor(colorSecondary);
        if (!filterRules.isEmpty() || !searchQuery.trim().isEmpty()) {
            status.setText("Найдено расходов: " + getFilteredAndSortedExpenses().size());
            panel.addView(status);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.bottomMargin = dp(12); panel.setLayoutParams(params);
        return panel;
    }

    private void showFilterRuleDialog(int editIndex) {
        List<ExpenseFieldDefinitionEntity> defs = new ArrayList<>(filterFieldDefinitions.values());
        java.util.Collections.sort(defs, (a, b) -> Integer.compare(a.sortOrder, b.sortOrder));
        if (defs.isEmpty()) {
            Toast.makeText(this, "Сначала добавьте пользовательское поле", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (ExpenseFieldDefinitionEntity d : defs) labels.add(d.name + " · " + d.fieldType);
        FilterRule old = editIndex >= 0 ? filterRules.get(editIndex) : null;
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));
        box.setOrientation(LinearLayout.VERTICAL);
        Spinner field = new Spinner(this);
        field.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        int initial = 0;
        if (old != null) for (int i = 0; i < defs.size(); i++) if (defs.get(i).id == old.fieldId) initial = i;
        field.setSelection(initial);
        box.addView(field);
        Spinner condition = new Spinner(this);
        box.addView(condition);
        EditText first = new EditText(this), second = new EditText(this);
        first.setSingleLine(true); second.setSingleLine(true);
        Button firstDate = new Button(this), secondDate = new Button(this);
        firstDate.setText("Дата начала");
        secondDate.setText("Дата окончания");
        TextView hint = new TextView(this);
        hint.setTextColor(colorSecondary); hint.setTextSize(12);
        box.addView(hint); box.addView(first); box.addView(second);
        box.addView(firstDate); box.addView(secondDate);
        final String[] previousType = {defs.get(initial).fieldType};
        final int[] previousFieldId = {-1};
        Runnable refresh = () -> {
            String type = defs.get(field.getSelectedItemPosition()).fieldType;
            String previousFirst = first.getText().toString();
            String previousSecond = second.getText().toString();
            String savedStart = (String) firstDate.getTag();
            String savedEnd = (String) secondDate.getTag();
            List<String> opts = new ArrayList<>();
            if ("DATE".equals(type)) {
                opts.add("За период"); opts.add("Текущий месяц"); opts.add("Текущий год"); opts.add("Последние 7 дней");
            } else if ("NUMBER".equals(type)) {
                opts.add("Между значениями"); opts.add("Не меньше"); opts.add("Не больше");
            } else { opts.add("Содержит"); opts.add("Точное совпадение"); }
            int selectedFieldId = defs.get(field.getSelectedItemPosition()).id;
            String oldCondition = old != null && old.fieldId == selectedFieldId ? old.condition : "";
            int selected = 0;
            if ("DATE".equals(type)) {
                if ("this_month".equals(oldCondition)) selected = 1;
                else if ("this_year".equals(oldCondition)) selected = 2;
                else if ("last_7_days".equals(oldCondition)) selected = 3;
            } else if ("NUMBER".equals(type)) {
                if ("number_min".equals(oldCondition)) selected = 1;
                else if ("number_max".equals(oldCondition)) selected = 2;
            } else if ("exact".equals(oldCondition)) selected = 1;
            condition.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, opts));
            condition.setSelection(selected);
            boolean sameType = type.equals(previousType[0]);
            if (old != null && old.fieldId == selectedFieldId && previousFieldId[0] == selectedFieldId && sameType) {
                first.setText(previousFirst); second.setText(previousSecond);
                if ("DATE".equals(type)) {
                    if (savedStart != null && !savedStart.isEmpty()) firstDate.setText("Дата начала: " + savedStart);
                    if (savedEnd != null && !savedEnd.isEmpty()) secondDate.setText("Дата окончания: " + savedEnd);
                }
            } else if (old != null && old.fieldId == selectedFieldId) {
                first.setText(old.value1); second.setText(old.value2);
                if (!old.value1.isEmpty()) { firstDate.setTag(old.value1); firstDate.setText("Дата начала: " + old.value1); }
                if (!old.value2.isEmpty()) { secondDate.setTag(old.value2); secondDate.setText("Дата окончания: " + old.value2); }
            } else {
                first.setText(""); second.setText(""); firstDate.setTag(null); secondDate.setTag(null);
            }
            first.setHint("NUMBER".equals(type) ? "Минимум" : "Текст");
            second.setHint("Максимум");
            updateFilterInputsVisibility(type, selected, first, second, firstDate, secondDate);
            if ("DATE".equals(type)) hint.setText("Для произвольного периода выберите даты начала и окончания.");
            else hint.setText("Условие применяется к сохранённому значению или результату формулы.");
            previousType[0] = type;
            previousFieldId[0] = selectedFieldId;
        };
        field.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) { refresh.run(); }
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        condition.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                String type = defs.get(field.getSelectedItemPosition()).fieldType;
                updateFilterInputsVisibility(type, pos, first, second, firstDate, secondDate);
            }
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        refresh.run();
        firstDate.setOnClickListener(v -> pickDate(firstDate, "Дата начала"));
        secondDate.setOnClickListener(v -> pickDate(secondDate, "Дата окончания"));
        new AlertDialog.Builder(this).setTitle(old == null ? "Добавить фильтр" : "Изменить фильтр").setView(box)
                .setNegativeButton("Отмена", null).setPositiveButton("Применить", (d, w) -> {
                    ExpenseFieldDefinitionEntity def = defs.get(field.getSelectedItemPosition());
                    String type = def.fieldType;
                    int c = condition.getSelectedItemPosition();
                    String cond;
                    if ("DATE".equals(type)) cond = new String[]{"date_range", "this_month", "this_year", "last_7_days"}[Math.min(c, 3)];
                    else if ("NUMBER".equals(type)) cond = new String[]{"number_between", "number_min", "number_max"}[Math.min(c, 2)];
                    else cond = c == 1 ? "exact" : "contains";
                    String v1 = "DATE".equals(type) ? (String) firstDate.getTag() : first.getText().toString().trim();
                    String v2 = "DATE".equals(type) ? (String) secondDate.getTag() : second.getText().toString().trim();
                    FilterRule rule = new FilterRule(def.id, cond, v1 == null ? "" : v1, v2 == null ? "" : v2);
                    if (editIndex >= 0) filterRules.set(editIndex, rule); else filterRules.add(rule);
                    updateExpensesList();
                }).show();
    }

    private void updateFilterInputsVisibility(String type, int conditionIndex, EditText first,
                                              EditText second, Button firstDate, Button secondDate) {
        if ("DATE".equals(type)) {
            boolean range = conditionIndex == 0;
            first.setVisibility(View.GONE); second.setVisibility(View.GONE);
            firstDate.setVisibility(range ? View.VISIBLE : View.GONE);
            secondDate.setVisibility(range ? View.VISIBLE : View.GONE);
        } else if ("NUMBER".equals(type)) {
            firstDate.setVisibility(View.GONE); secondDate.setVisibility(View.GONE);
            first.setVisibility(View.VISIBLE);
            second.setVisibility(conditionIndex == 0 ? View.VISIBLE : View.GONE);
            first.setHint(conditionIndex == 0 ? "Минимум" : "Число");
            second.setHint("Максимум");
        } else {
            firstDate.setVisibility(View.GONE); secondDate.setVisibility(View.GONE);
            first.setVisibility(View.VISIBLE); second.setVisibility(View.GONE);
            first.setHint("Текст");
        }
    }

    private void pickDate(Button button, String title) {
        Calendar cal=Calendar.getInstance(); String current=(String)button.getTag();
        if(current!=null&&!current.isEmpty()) try { cal.setTimeInMillis(parseDate(current)); } catch(Exception ignored){}
        new DatePickerDialog(this,(view,y,m,day)->{ Calendar selected=Calendar.getInstance(); selected.set(y,m,day); SimpleDateFormat f=new SimpleDateFormat("dd.MM.yyyy",Locale.getDefault()); String value=f.format(selected.getTime()); button.setTag(value); button.setText(title+": "+value); },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void showSortDialog() {
        List<ExpenseFieldDefinitionEntity> defs = new ArrayList<>();
        for (ExpenseFieldDefinitionEntity def : filterFieldDefinitions.values())
            if ("NUMBER".equals(def.fieldType) || "DATE".equals(def.fieldType)) defs.add(def);
        java.util.Collections.sort(defs, (a, b) -> Integer.compare(a.sortOrder, b.sortOrder));
        if (defs.isEmpty()) {
            Toast.makeText(this, "Нет числовых или датовых полей для сортировки", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> names = new ArrayList<>();
        for (ExpenseFieldDefinitionEntity def : defs) names.add(def.name);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.setOrientation(LinearLayout.VERTICAL);
        Spinner fieldSpinner = new Spinner(this);
        fieldSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        Spinner directionSpinner = new Spinner(this);
        List<String> directions = java.util.Arrays.asList("По возрастанию", "По убыванию");
        directionSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, directions));
        int currentField = 0, currentDirection = 0;
        for (int i = 0; i < defs.size(); i++) {
            String asc = "field_asc:" + defs.get(i).id;
            String desc = "field_desc:" + defs.get(i).id;
            if (asc.equals(sortMode)) { currentField = i; currentDirection = 0; }
            if (desc.equals(sortMode)) { currentField = i; currentDirection = 1; }
        }
        fieldSpinner.setSelection(currentField); directionSpinner.setSelection(currentDirection);
        box.addView(fieldSpinner); box.addView(directionSpinner);
        new AlertDialog.Builder(this).setTitle("Сортировка").setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (dialog, which) -> {
                    ExpenseFieldDefinitionEntity selected = defs.get(fieldSpinner.getSelectedItemPosition());
                    sortMode = (directionSpinner.getSelectedItemPosition() == 0 ? "field_asc:" : "field_desc:") + selected.id;
                    updateExpensesList();
                }).show();
    }

    private String effectiveFieldValue(ExpenseEntity expense, int fieldId) {
        Map<Integer,String> values=rawFieldValues.get(expense.id); return values==null?null:values.get(fieldId);
    }

    private boolean matchesRule(ExpenseEntity expense, FilterRule rule) {
        ExpenseFieldDefinitionEntity def=filterFieldDefinitions.get(rule.fieldId); if(def==null)return false;
        String value=effectiveFieldValue(expense,rule.fieldId); if(value==null)return false;
        if("NUMBER".equals(def.fieldType)) try {
            double n=Double.parseDouble(value.replace(',','.'));
            if("number_between".equals(rule.condition)){ if(!rule.value1.isEmpty()&&n<Double.parseDouble(rule.value1.replace(',','.')))return false; if(!rule.value2.isEmpty()&&n>Double.parseDouble(rule.value2.replace(',','.')))return false; }
            else if("number_min".equals(rule.condition)&&!rule.value1.isEmpty()&&n<Double.parseDouble(rule.value1.replace(',','.')))return false;
            else if("number_max".equals(rule.condition)&&!rule.value1.isEmpty()&&n>Double.parseDouble(rule.value1.replace(',','.')))return false;
            return true;
        } catch(Exception e){return false;}
        if("DATE".equals(def.fieldType)) try {
            Calendar now=Calendar.getInstance(); long start,end;
            if("this_month".equals(rule.condition)){now.set(Calendar.DAY_OF_MONTH,1);startOfDay(now);start=now.getTimeInMillis();now.add(Calendar.MONTH,1);startOfDay(now);end=now.getTimeInMillis()-1;}
            else if("this_year".equals(rule.condition)){now.set(Calendar.DAY_OF_YEAR,1);startOfDay(now);start=now.getTimeInMillis();now.add(Calendar.YEAR,1);startOfDay(now);end=now.getTimeInMillis()-1;}
            else if("last_7_days".equals(rule.condition)){end=System.currentTimeMillis();now.add(Calendar.DAY_OF_YEAR,-6);startOfDay(now);start=now.getTimeInMillis();}
            else {long[] range=parseDateRange(rule.value1,rule.value2);start=range[0];end=range[1];}
            long valueDate=parseDate(value);return valueDate>=start&&valueDate<=end;
        } catch(Exception e){return false;}
        String a=value.toLowerCase(Locale.ROOT),b=rule.value1.toLowerCase(Locale.ROOT);
        return "exact".equals(rule.condition)?a.equals(b):a.contains(b);
    }

    private List<ExpenseEntity> getFilteredAndSortedExpenses() {
        List<ExpenseEntity> result=new ArrayList<>(); String query=searchQuery==null?"":searchQuery.trim().toLowerCase(Locale.ROOT);
        for(ExpenseEntity expense:expenses){
            if(!query.isEmpty()){
                boolean found=expense.description!=null&&expense.description.toLowerCase(Locale.ROOT).contains(query);
                Map<Integer,String> values=rawFieldValues.get(expense.id);
                if(!found&&values!=null) for(Map.Entry<Integer,String> e:values.entrySet()){
                    ExpenseFieldDefinitionEntity def=filterFieldDefinitions.get(e.getKey());
                    if(((def==null?"":def.name)+" "+e.getValue()).toLowerCase(Locale.ROOT).contains(query)){found=true;break;}
                }
                if(!found)continue;
            }
            boolean matches=true; for(FilterRule rule:filterRules) if(!matchesRule(expense,rule)){matches=false;break;}
            if(matches)result.add(expense);
        }
        if(sortMode!=null&&!sortMode.isEmpty()){
            final String[] parts=sortMode.split(":"); final boolean ascending=parts[0].equals("field_asc"); final int fieldId=parts.length>1?Integer.parseInt(parts[1]):-1;
            final ExpenseFieldDefinitionEntity def=filterFieldDefinitions.get(fieldId);
            java.util.Collections.sort(result,(a,b)->{
                String av=effectiveFieldValue(a,fieldId),bv=effectiveFieldValue(b,fieldId); int cmp;
                if(av==null&&bv==null)cmp=0; else if(av==null)cmp=1; else if(bv==null)cmp=-1;
                else if(def!=null&&"NUMBER".equals(def.fieldType)) try{cmp=Double.compare(Double.parseDouble(av.replace(',','.')),Double.parseDouble(bv.replace(',','.')));}catch(Exception e){cmp=compareNullable(av,bv);}
                else try{cmp=Long.compare(parseDate(av),parseDate(bv));}catch(Exception e){cmp=compareNullable(av,bv);}
                return ascending?cmp:-cmp;
            });
        }
        return result;
    }

    private String conditionLabel(FilterRule rule) {
        switch(rule.condition){case "date_range":return "период";case "this_month":return "этот месяц";case "this_year":return "этот год";case "last_7_days":return "7 дней";case "number_between":return "диапазон";case "number_min":return "от";case "number_max":return "до";case "exact":return "точно";default:return "содержит";}
    }

    private int compareNullable(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        return a.compareToIgnoreCase(b);
    }

    private void startOfDay(Calendar calendar) {
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
    }

    private long[] parseDateRange(String from, String to) {
        try {
            long start = from == null || from.trim().isEmpty()
                    ? Long.MIN_VALUE : parseDate(from);
            long end = to == null || to.trim().isEmpty()
                    ? Long.MAX_VALUE : parseDate(to) + 24L * 60L * 60L * 1000L - 1L;
            return new long[]{start, end};
        } catch (Exception e) {
            return new long[]{Long.MIN_VALUE, Long.MIN_VALUE};
        }
    }

    private long parseDate(String value) throws Exception {
        SimpleDateFormat format = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        format.setLenient(false);
        return format.parse(value.trim()).getTime();
    }

    // Отображение списка расходов

    private void updateExpensesList() {

        expensesContainer.removeAllViews();
        expensesContainer.addView(buildFilterToolbar());
        expensesContainer.addView(emptyExpensesMessage);

        List<ExpenseEntity> visibleExpenses = getFilteredAndSortedExpenses();
        boolean isEmpty = visibleExpenses.isEmpty();

        emptyExpensesMessage.setText(!filterRules.isEmpty() || !searchQuery.trim().isEmpty()
                ? "По заданным условиям расходы не найдены" : "Расходов пока нет");
        emptyExpensesMessage.setVisibility(isEmpty ? View.VISIBLE : View.GONE);

        // При скрытии убираем все карточки целиком: не остаются ни заголовки,
        // ни свёрнутые блоки, ни другие элементы отдельных расходов.
        if (allExpensesHidden && !isEmpty) {
            emptyExpensesMessage.setVisibility(View.GONE);
            return;
        }

        for (ExpenseEntity expense : visibleExpenses) {

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(
                    dp(14),
                    dp(12),
                    dp(14),
                    dp(10)
            );

            GradientDrawable cardBackground = new GradientDrawable();
            cardBackground.setColor(Color.WHITE);
            cardBackground.setCornerRadius(dp(13));
            cardBackground.setStroke(
                    dp(1),
                    Color.rgb(226, 231, 239)
            );

            card.setBackground(cardBackground);
            card.setElevation(dp(1));

            LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            cardParams.bottomMargin = dp(10);

            // Заголовок и содержимое карточки.
            TextView title = new TextView(this);
            title.setText("Расход №" + (expenses.indexOf(expense) + 1));
            title.setTextSize(16);
            title.setTextColor(Color.rgb(38, 54, 75));
            title.setTypeface(null, Typeface.BOLD);
            card.addView(title);

            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            card.addView(content);

            List<String> displayValues = expenseValuesForDisplay.get(expense.id);
            if (displayValues != null && !displayValues.isEmpty()) {
                for (String line : displayValues) {
                    TextView valueView = new TextView(this);
                    valueView.setText(line);
                    valueView.setTextSize(13);
                    valueView.setTextColor(Color.rgb(104, 119, 138));
                    LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
                    valueParams.topMargin = dp(4);
                    content.addView(valueView, valueParams);
                }
            } else {
                TextView empty = new TextView(this);
                empty.setText("Нет заполненных значений");
                empty.setTextSize(12);
                empty.setTextColor(colorSecondary);
                content.addView(empty);
            }

            if (expense.description != null && !expense.description.trim().isEmpty()) {
                TextView commentView = new TextView(this);
                commentView.setText("Комментарий: " + expense.description);
                commentView.setTextSize(13);
                commentView.setTextColor(Color.rgb(70, 83, 101));
                LinearLayout.LayoutParams commentParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                commentParams.topMargin = dp(6);
                content.addView(commentView, commentParams);
            }

            // Данные вложений загружаются заранее в loadExpenses()
            // на фоновом потоке. Здесь, на UI-потоке, к Room не обращаемся.
            List<ExpenseAttachmentEntity> attachments =
                    attachmentsForDisplay.get(expense.id);
            if (attachments != null && !attachments.isEmpty()) {
                TextView attachmentSummary = new TextView(this);
                attachmentSummary.setText("Вложения: " + attachments.size());
                attachmentSummary.setTextColor(colorAccent);
                attachmentSummary.setTextSize(13);
                attachmentSummary.setPadding(0, dp(7), 0, dp(3));
                attachmentSummary.setOnClickListener(v -> showAttachmentsDialog(expense));
                content.addView(attachmentSummary);
            }

            // Строка с кнопками
            LinearLayout buttonsRow = new LinearLayout(this);
            buttonsRow.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout.LayoutParams buttonsParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(30)
                    );

            buttonsParams.topMargin = dp(9);

            // Редактирование
            Button editButton = new Button(this);

            editButton.setText("Изменить");
            editButton.setAllCaps(false);
            editButton.setTextSize(11);
            editButton.setTextColor(Color.rgb(55, 101, 165));
            editButton.setPadding(dp(4), 0, dp(4), 0);
            editButton.setMinHeight(0);
            editButton.setMinimumHeight(0);
            editButton.setMinWidth(0);
            editButton.setMinimumWidth(0);

            GradientDrawable editBackground = new GradientDrawable();
            editBackground.setColor(Color.rgb(234, 240, 250));
            editBackground.setCornerRadius(dp(8));

            editButton.setBackground(editBackground);

            LinearLayout.LayoutParams editParams =
                    new LinearLayout.LayoutParams(
                            0,
                            dp(30),
                            1
                    );

            editParams.rightMargin = dp(5);

            buttonsRow.addView(editButton, editParams);

            editButton.setOnClickListener(v ->
                    showExpenseDialog(expense)
            );

            Button attachmentButton = new Button(this);
            attachmentButton.setText("Файлы");
            attachmentButton.setAllCaps(false);
            attachmentButton.setTextSize(11);
            attachmentButton.setTextColor(colorAccent);
            attachmentButton.setPadding(dp(3), 0, dp(3), 0);
            attachmentButton.setMinHeight(0);
            attachmentButton.setMinimumHeight(0);
            attachmentButton.setMinWidth(0);
            attachmentButton.setMinimumWidth(0);
            GradientDrawable attachmentBackground = new GradientDrawable();
            attachmentBackground.setColor(Color.rgb(235, 243, 255));
            attachmentBackground.setCornerRadius(dp(8));
            attachmentButton.setBackground(attachmentBackground);
            LinearLayout.LayoutParams attachmentParams =
                    new LinearLayout.LayoutParams(0, dp(30), 1);
            attachmentParams.leftMargin = dp(5);
            buttonsRow.addView(attachmentButton, attachmentParams);
            attachmentButton.setOnClickListener(v -> chooseAttachments(expense.id));

            // Удаление
            Button deleteButton = new Button(this);

            deleteButton.setText("Удалить");
            deleteButton.setAllCaps(false);
            deleteButton.setTextSize(11);
            deleteButton.setTextColor(Color.rgb(196, 79, 91));
            deleteButton.setPadding(dp(4), 0, dp(4), 0);
            deleteButton.setMinHeight(0);
            deleteButton.setMinimumHeight(0);
            deleteButton.setMinWidth(0);
            deleteButton.setMinimumWidth(0);

            GradientDrawable deleteBackground = new GradientDrawable();
            deleteBackground.setColor(Color.rgb(251, 237, 238));
            deleteBackground.setCornerRadius(dp(8));

            deleteButton.setBackground(deleteBackground);

            LinearLayout.LayoutParams deleteParams =
                    new LinearLayout.LayoutParams(
                            0,
                            dp(30),
                            1
                    );

            deleteParams.leftMargin = dp(5);

            buttonsRow.addView(deleteButton, deleteParams);

            deleteButton.setOnClickListener(v ->
                    showDeleteConfirmation(expense)
            );

            content.addView(buttonsRow, buttonsParams);

            expensesContainer.addView(card, cardParams);
        }
    }


    // Открытие системного выбора файлов для конкретного расхода.
    private void chooseAttachments(int expenseId) {
        pendingAttachmentExpenseId = expenseId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_ATTACHMENTS);
        } catch (Exception e) {
            pendingAttachmentExpenseId = -1;
            Toast.makeText(this, "Не удалось открыть выбор файлов", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SAVE_ATTACHMENT) {
            ExpenseAttachmentEntity attachment = pendingDownloadAttachment;
            pendingDownloadAttachment = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && attachment != null) {
                saveAttachmentToUri(attachment, data.getData());
            }
            return;
        }

        if (requestCode == REQUEST_SAVE_ATTACHMENT) {
            ExpenseAttachmentEntity attachment = pendingDownloadAttachment;
            pendingDownloadAttachment = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && attachment != null) {
                saveAttachmentToUri(attachment, data.getData());
            }
            return;
        }

        if (requestCode != REQUEST_ATTACHMENTS) return;

        final int expenseId = pendingAttachmentExpenseId;
        pendingAttachmentExpenseId = -1;
        if (resultCode != RESULT_OK || data == null || expenseId <= 0) return;

        List<Uri> selectedUris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri uri = data.getClipData().getItemAt(i).getUri();
                if (uri != null) selectedUris.add(uri);
            }
        } else if (data.getData() != null) {
            selectedUris.add(data.getData());
        }
        if (selectedUris.isEmpty()) return;

        databaseExecutor.execute(() -> {
            int savedCount = 0;
            for (Uri uri : selectedUris) {
                try {
                    String mimeType = getContentResolver().getType(uri);
                    if (mimeType == null || !(mimeType.startsWith("image/")
                            || "application/pdf".equals(mimeType))) {
                        continue;
                    }

                    String fileName = getAttachmentDisplayName(uri);
                    String extension = getFileExtension(fileName, mimeType);
                    File copiedFile = AttachmentStorage.copyFromUri(this, uri, extension);
                    String relativePath = "expense_attachments/" + copiedFile.getName();
                    ExpenseAttachmentEntity attachment = new ExpenseAttachmentEntity(
                            expenseId, fileName, mimeType, relativePath, copiedFile.length());
                    database.expenseAttachmentDao().insert(attachment);
                    savedCount++;
                } catch (Exception e) {
                    android.util.Log.e("ExpensesActivity", "Не удалось сохранить вложение", e);
                }
            }
            final int resultCount = savedCount;
            runOnUiThread(() -> {
                if (resultCount == 0) {
                    Toast.makeText(this, "Не удалось добавить выбранные файлы",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Добавлено файлов: " + resultCount,
                            Toast.LENGTH_SHORT).show();
                }
                loadExpenses();
            });
        });
    }

    private String getAttachmentDisplayName(Uri uri) {
        String name = null;
        try (android.database.Cursor cursor = getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = cursor.getString(index);
            }
        } catch (Exception ignored) {
        }
        if (name == null || name.trim().isEmpty()) name = "Вложение";
        return name;
    }

    private String getFileExtension(String fileName, String mimeType) {
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            return fileName.substring(dot).replaceAll("[^A-Za-z0-9.]", "");
        }
        if (mimeType != null && mimeType.equals("application/pdf")) return ".pdf";
        if (mimeType != null && mimeType.equals("image/png")) return ".png";
        if (mimeType != null && (mimeType.equals("image/jpeg") || mimeType.equals("image/jpg"))) return ".jpg";
        if (mimeType != null && mimeType.equals("image/webp")) return ".webp";
        return ".img";
    }

    // Список прикреплённых файлов с возможностью скачать или удалить файл.
    private void showAttachmentsDialog(ExpenseEntity expense) {
        databaseExecutor.execute(() -> {
            List<ExpenseAttachmentEntity> attachments =
                    database.expenseAttachmentDao().getByExpenseId(expense.id);
            runOnUiThread(() -> buildAttachmentsDialog(expense, attachments));
        });
    }

    private void buildAttachmentsDialog(ExpenseEntity expense,
                                        List<ExpenseAttachmentEntity> attachments) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(8));

        if (attachments == null || attachments.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("К этому расходу пока не прикреплены файлы.");
            empty.setTextColor(colorSecondary);
            empty.setPadding(0, dp(12), 0, dp(12));
            content.addView(empty);
        } else {
            for (ExpenseAttachmentEntity attachment : attachments) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(5), 0, dp(5));

                TextView name = new TextView(this);
                name.setText(attachment.fileName == null ? "Вложение" : attachment.fileName);
                name.setTextColor(colorText);
                name.setTextSize(13);
                name.setMaxLines(2);
                row.addView(name, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));

                Button download = new Button(this);
                download.setText("Скачать");
                download.setAllCaps(false);
                download.setTextSize(11);
                row.addView(download);
                download.setOnClickListener(v -> downloadAttachment(attachment));

                Button delete = new Button(this);
                delete.setText("Удалить");
                delete.setAllCaps(false);
                delete.setTextSize(11);
                delete.setTextColor(colorDanger);
                row.addView(delete);
                delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                        .setTitle("Удалить вложение?")
                        .setMessage(attachment.fileName)
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Удалить", (d, which) -> {
                            databaseExecutor.execute(() -> {
                                database.expenseAttachmentDao().delete(attachment);
                                AttachmentStorage.delete(this, attachment.relativePath);
                                runOnUiThread(() -> {
                                    loadExpenses();
                                    showAttachmentsDialog(expense);
                                });
                            });
                        }).show());

                content.addView(row);
                View separator = new View(this);
                separator.setBackgroundColor(Color.rgb(230, 233, 238));
                content.addView(separator, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }

        new AlertDialog.Builder(this)
                .setTitle("Вложения к расходу")
                .setView(content)
                .setPositiveButton("Добавить файлы", (dialog, which) -> chooseAttachments(expense.id))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    /**
     * Предлагает пользователю выбрать место сохранения файла.
     * Используется системный диалог Android «Сохранить в…».
     */
    private void downloadAttachment(ExpenseAttachmentEntity attachment) {
        File sourceFile;
        try {
            sourceFile = AttachmentStorage.resolve(this, attachment.relativePath);
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось найти файл вложения",
                    Toast.LENGTH_LONG).show();
            return;
        }

        if (sourceFile == null || !sourceFile.exists()) {
            Toast.makeText(this, "Файл вложения не найден", Toast.LENGTH_LONG).show();
            return;
        }

        pendingDownloadAttachment = attachment;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(attachment.mimeType == null
                ? "application/octet-stream" : attachment.mimeType);
        intent.putExtra(Intent.EXTRA_TITLE,
                attachment.fileName == null || attachment.fileName.trim().isEmpty()
                        ? sourceFile.getName() : attachment.fileName);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

        try {
            startActivityForResult(intent, REQUEST_SAVE_ATTACHMENT);
        } catch (Exception e) {
            pendingDownloadAttachment = null;
            Toast.makeText(this, "Не удалось открыть сохранение файла",
                    Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Копирует вложение из внутреннего хранилища приложения в выбранное пользователем место.
     */
    private void saveAttachmentToUri(ExpenseAttachmentEntity attachment, Uri destinationUri) {
        databaseExecutor.execute(() -> {
            boolean success = false;
            try {
                File sourceFile = AttachmentStorage.resolve(this, attachment.relativePath);
                if (sourceFile == null || !sourceFile.exists()) {
                    throw new java.io.FileNotFoundException("Файл вложения не найден");
                }

                try (java.io.InputStream input = new java.io.FileInputStream(sourceFile);
                     java.io.OutputStream output =
                             getContentResolver().openOutputStream(destinationUri, "wt")) {
                    if (output == null) {
                        throw new java.io.IOException("Не удалось открыть файл назначения");
                    }
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        output.write(buffer, 0, count);
                    }
                    output.flush();
                }
                success = true;
            } catch (Exception e) {
                android.util.Log.e("ExpensesActivity", "Не удалось скачать вложение", e);
            }

            final boolean saved = success;
            runOnUiThread(() -> Toast.makeText(this,
                    saved ? "Файл сохранён" : "Не удалось сохранить файл",
                    Toast.LENGTH_LONG).show());
        });
    }

    // Подтверждение удаления
    private void showDeleteConfirmation(ExpenseEntity expense) {

        new AlertDialog.Builder(this)
                .setTitle("Удалить расход?")
                .setMessage("Эта запись будет удалена без возможности восстановления.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {

                    databaseExecutor.execute(() -> {

                        List<ExpenseAttachmentEntity> oldAttachments =
                                database.expenseAttachmentDao().getByExpenseId(expense.id);
                        database.expenseDao().delete(expense);
                        for (ExpenseAttachmentEntity attachment : oldAttachments) {
                            AttachmentStorage.delete(this, attachment.relativePath);
                        }

                        runOnUiThread(this::loadExpenses);
                    });
                })
                .show();
    }


    // ------------------------------------------------------------
    // Управление общими константами внутри вкладки «Расходы».
    // ------------------------------------------------------------

    private void showConstantsDialog() {
        databaseExecutor.execute(() -> {
            List<ConstantEntity> constants = database.constantDao().getAll();
            runOnUiThread(() -> buildConstantsDialog(constants));
        });
    }

    private void buildConstantsDialog(List<ConstantEntity> constants) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(8));

        Button addButton = new Button(this);
        addButton.setText("+ Добавить константу");
        addButton.setAllCaps(false);
        addButton.setTextColor(colorAccent);
        content.addView(addButton);

        ScrollView scrollView = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(list);
        content.addView(scrollView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(350)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Константы")
                .setView(content)
                .setNegativeButton("Закрыть", null)
                .create();

        if (constants == null || constants.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Констант пока нет");
            empty.setTextColor(colorSecondary);
            empty.setTextSize(14);
            empty.setGravity(android.view.Gravity.CENTER);
            empty.setPadding(0, dp(24), 0, dp(24));
            list.addView(empty);
        } else {
            for (ConstantEntity constant : constants) {
                addConstantRow(list, constant, dialog);
            }
        }

        addButton.setOnClickListener(v -> {
            dialog.dismiss();
            showConstantEditDialog(null, this::showConstantsDialog);
        });

        dialog.show();
    }

    private void addConstantRow(
            LinearLayout container,
            ConstantEntity constant,
            AlertDialog parentDialog
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(247, 249, 252));
        background.setCornerRadius(dp(10));
        background.setStroke(dp(1), Color.rgb(226, 231, 239));
        row.setBackground(background);

        TextView nameView = new TextView(this);
        nameView.setText(constant.name == null ? "Без названия" : constant.name);
        nameView.setTextColor(colorText);
        nameView.setTextSize(15);
        nameView.setTypeface(null, Typeface.BOLD);
        row.addView(nameView);

        String unit = constant.unit == null || constant.unit.trim().isEmpty()
                ? "" : " " + constant.unit.trim();
        TextView valueView = new TextView(this);
        valueView.setText((constant.value == null ? "" : constant.value) + unit);
        valueView.setTextColor(colorSecondary);
        valueView.setTextSize(14);
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        valueParams.topMargin = dp(3);
        row.addView(valueView, valueParams);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        Button editButton = new Button(this);
        editButton.setText("Изменить");
        editButton.setAllCaps(false);
        editButton.setTextSize(12);

        Button deleteButton = new Button(this);
        deleteButton.setText("Удалить");
        deleteButton.setAllCaps(false);
        deleteButton.setTextSize(12);
        deleteButton.setTextColor(colorDanger);

        buttons.addView(editButton, new LinearLayout.LayoutParams(
                0, dp(42), 1));
        buttons.addView(deleteButton, new LinearLayout.LayoutParams(
                0, dp(42), 1));

        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonsParams.topMargin = dp(4);
        row.addView(buttons, buttonsParams);

        editButton.setOnClickListener(v -> {
            parentDialog.dismiss();
            showConstantEditDialog(constant, this::showConstantsDialog);
        });

        deleteButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Удалить константу?")
                .setMessage("Константа будет удалена из общего списка.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (d, which) ->
                        databaseExecutor.execute(() -> {
                            database.constantDao().delete(constant);
                            FormulaRecalculator.recalculateAll(database);
                            runOnUiThread(() -> {
                                parentDialog.dismiss();
                                loadExpenses();
                                showConstantsDialog();
                            });
                        }))
                .show());

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        container.addView(row, rowParams);
    }

    private void showConstantEditDialog(
            ConstantEntity existing,
            Runnable onSaved
    ) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);

        EditText nameInput = new EditText(this);
        nameInput.setHint("Название");
        nameInput.setSingleLine(true);
        form.addView(nameInput);

        EditText valueInput = new EditText(this);
        valueInput.setHint("Числовое значение");
        valueInput.setSingleLine(true);
        valueInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        form.addView(valueInput);

        EditText unitInput = new EditText(this);
        unitInput.setHint("Единица измерения (необязательно)");
        unitInput.setSingleLine(true);
        form.addView(unitInput);

        if (existing != null) {
            nameInput.setText(existing.name);
            valueInput.setText(existing.value);
            unitInput.setText(existing.unit);
        }

        AlertDialog editDialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Новая константа" : "Изменить константу")
                .setView(form)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null)
                .create();

        editDialog.setOnShowListener(ignored ->
                editDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String name = nameInput.getText().toString().trim();
                    String value = valueInput.getText().toString().trim();
                    String unit = unitInput.getText().toString().trim();

                    if (name.isEmpty()) {
                        nameInput.setError("Введите название");
                        return;
                    }
                    if (value.isEmpty()) {
                        valueInput.setError("Введите значение");
                        return;
                    }
                    try {
                        new BigDecimal(value.replace(',', '.'));
                    } catch (NumberFormatException exception) {
                        valueInput.setError("Введите корректное число");
                        return;
                    }

                    ConstantEntity constant = existing == null
                            ? new ConstantEntity(name, value.replace(',', '.'),
                                    unit.isEmpty() ? null : unit)
                            : existing;
                    constant.name = name;
                    constant.value = value.replace(',', '.');
                    constant.unit = unit.isEmpty() ? null : unit;

                    databaseExecutor.execute(() -> {
                        ConstantEntity duplicate = database.constantDao().getByName(name);
                        boolean duplicateExists = duplicate != null
                                && (existing == null || duplicate.id != existing.id);

                        if (duplicateExists) {
                            runOnUiThread(() -> nameInput.setError(
                                    "Константа с таким названием уже существует"));
                            return;
                        }

                        if (existing == null) {
                            database.constantDao().insert(constant);
                        } else {
                            database.constantDao().update(constant);
                        }
                        FormulaRecalculator.recalculateAll(database);

                        runOnUiThread(() -> {
                            editDialog.dismiss();
                            loadExpenses();
                            if (onSaved != null) onSaved.run();
                        });
                    });
                }));

        editDialog.show();
    }

    // Перевод dp в px
    private int dp(float value) {

        return (int) (value *
                getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (databaseExecutor != null) {
            databaseExecutor.shutdown();
        }
    }
}
