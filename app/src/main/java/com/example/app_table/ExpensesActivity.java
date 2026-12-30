
package com.example.app_table;

import android.app.AlertDialog;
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

    private LinearLayout expensesContainer;
    private TextView emptyExpensesMessage;
    private TextView categoryNameTitle;

    private AppDatabase database;
    private ExecutorService databaseExecutor;

    private List<ExpenseEntity> expenses = new ArrayList<>();
    private final Map<Integer, List<String>> expenseValuesForDisplay = new HashMap<>();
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

    // Загрузка расходов и их пользовательских значений.
    private void loadExpenses() {
        databaseExecutor.execute(() -> {
            List<ExpenseEntity> loaded = database.expenseDao().getByCategoryId(categoryId);
            Map<Integer, List<String>> display = new HashMap<>();
            for (ExpenseEntity expense : loaded) {
                List<ExpenseFieldValueEntity> values =
                        database.expenseFieldValueDao().getByExpenseId(expense.id);
                List<Integer> ids = new ArrayList<>();
                for (ExpenseFieldValueEntity value : values) ids.add(value.fieldDefinitionId);
                Map<Integer, ExpenseFieldDefinitionEntity> definitions = new HashMap<>();
                if (!ids.isEmpty()) {
                    for (ExpenseFieldDefinitionEntity def :
                            database.expenseFieldDefinitionDao().getByIds(ids)) {
                        definitions.put(def.id, def);
                    }
                }
                List<String> lines = new ArrayList<>();
                for (ExpenseFieldValueEntity value : values) {
                    ExpenseFieldDefinitionEntity def = definitions.get(value.fieldDefinitionId);
                    if (def != null && value.value != null && !value.value.trim().isEmpty()) {
                        String suffix = def.unit == null || def.unit.trim().isEmpty()
                                ? "" : " " + def.unit;
                        lines.add(def.name + ": " + value.value + suffix);
                    }
                }
                display.put(expense.id, lines);
            }
            runOnUiThread(() -> {
                expenses.clear();
                expenses.addAll(loaded);
                expenseValuesForDisplay.clear();
                expenseValuesForDisplay.putAll(display);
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
                .setMessage("Поле исчезнет из следующих расходов. Уже сохранённые значения останутся в истории.")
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

    // Отображение списка расходов

    private void updateExpensesList() {

        expensesContainer.removeAllViews();
        expensesContainer.addView(emptyExpensesMessage);

        boolean isEmpty = expenses.isEmpty();

        emptyExpensesMessage.setVisibility(
                isEmpty ? View.VISIBLE : View.GONE
        );

        // При скрытии убираем все карточки целиком: не остаются ни заголовки,
        // ни свёрнутые блоки, ни другие элементы отдельных расходов.
        if (allExpensesHidden && !isEmpty) {
            emptyExpensesMessage.setVisibility(View.GONE);
            return;
        }

        for (ExpenseEntity expense : expenses) {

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

    // Подтверждение удаления
    private void showDeleteConfirmation(ExpenseEntity expense) {

        new AlertDialog.Builder(this)
                .setTitle("Удалить расход?")
                .setMessage("Эта запись будет удалена без возможности восстановления.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {

                    databaseExecutor.execute(() -> {

                        database.expenseDao().delete(expense);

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
