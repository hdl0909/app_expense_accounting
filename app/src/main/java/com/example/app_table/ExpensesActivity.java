
package com.example.app_table;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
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
    }

    // Форма расхода состоит только из пользовательских полей категории.
    private void showExpenseDialog(ExpenseEntity existingExpense) {
        boolean editing = existingExpense != null;
        databaseExecutor.execute(() -> {
            List<ExpenseFieldDefinitionEntity> definitions =
                    database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
            List<ExpenseFieldValueEntity> oldValues = editing
                    ? database.expenseFieldValueDao().getByExpenseId(existingExpense.id)
                    : new ArrayList<>();
            Map<Integer, String> values = new HashMap<>();
            for (ExpenseFieldValueEntity value : oldValues) values.put(value.fieldDefinitionId, value.value);
            runOnUiThread(() -> buildExpenseDialog(existingExpense, definitions, values));
        });
    }

    private void buildExpenseDialog(ExpenseEntity existingExpense,
                                    List<ExpenseFieldDefinitionEntity> definitions,
                                    Map<Integer, String> oldValues) {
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
                        oldValues.get(definition.id));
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
                fieldsContainer, fieldInputs));

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    List<ExpenseFieldValueEntity> valuesToSave = new ArrayList<>();
                    for (FieldInput field : fieldInputs) {
                        String value;
                        if ("DATE".equals(field.definition.fieldType)) {
                            value = field.selectedDate == null ? ""
                                    : new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
                                    .format(field.selectedDate.getTime());
                        } else {
                            value = field.input.getText().toString().trim();
                        }
                        if (!value.isEmpty()) {
                            valuesToSave.add(new ExpenseFieldValueEntity(
                                    editing ? existingExpense.id : 0,
                                    field.definition.id, value));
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
                                    expenseId, value.fieldDefinitionId, value.value));
                        }
                        if (!finalValues.isEmpty()) database.expenseFieldValueDao().insertAll(finalValues);
                        runOnUiThread(() -> {
                            dialog.dismiss();
                            loadExpenses();
                        });
                    });
                }));
        dialog.show();
    }

    private void addFieldInput(LinearLayout container, List<FieldInput> inputs,
                               ExpenseFieldDefinitionEntity definition, String savedValue) {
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
        Button remove = new Button(this);
        remove.setText("Удалить");
        remove.setAllCaps(false);
        remove.setTextSize(11);
        remove.setTextColor(colorDanger);
        heading.addView(remove);
        block.addView(heading);

        FieldInput field = new FieldInput();
        field.definition = definition;
        if ("DATE".equals(definition.fieldType)) {
            Button date = new Button(this);
            date.setAllCaps(false);
            date.setTextSize(14);
            date.setTextColor(colorAccent);

            // Дата необязательна: до выбора календаря значение пустое.
            Calendar selectedDate = null;
            SimpleDateFormat dateFormat =
                    new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
            if (savedValue != null && !savedValue.trim().isEmpty()) {
                try {
                    Date parsedDate = dateFormat.parse(savedValue);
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
            input.setHint("Необязательно");
            input.setInputType("NUMBER".equals(definition.fieldType)
                    ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            if (savedValue != null) input.setText(savedValue);
            field.input = input;
            block.addView(input);
        }
        inputs.add(field);
        remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Удалить поле из формы?")
                .setMessage("Поле исчезнет из следующих расходов. Уже сохранённые значения останутся в истории.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (d, which) -> {
                    databaseExecutor.execute(() -> {
                        database.expenseFieldDefinitionDao().deactivate(definition.id);
                        runOnUiThread(() -> {
                            inputs.remove(field);
                            container.removeView(block);
                        });
                    });
                }).show());
    }

    private void showCreateFieldDialog(List<ExpenseFieldDefinitionEntity> definitions,
                                       LinearLayout fieldsContainer,
                                       List<FieldInput> inputs) {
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
                        runOnUiThread(() -> {
                            definitions.add(definition);
                            addFieldInput(fieldsContainer, inputs, definition, null);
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
                            dp(34)
                    );

            buttonsParams.topMargin = dp(9);

            // Редактирование
            Button editButton = new Button(this);

            editButton.setText("Изменить");
            editButton.setAllCaps(false);
            editButton.setTextSize(12);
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
                            dp(34),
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
            deleteButton.setTextSize(12);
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
                            dp(34),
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
                            runOnUiThread(() -> {
                                parentDialog.dismiss();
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

                        runOnUiThread(() -> {
                            editDialog.dismiss();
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
