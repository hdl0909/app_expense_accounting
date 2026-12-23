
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

        loadExpenses();
    }

    // Загрузка расходов из базы данных
    private void loadExpenses() {

        databaseExecutor.execute(() -> {

            List<ExpenseEntity> loadedExpenses =
                    database.expenseDao().getByCategoryId(categoryId);

            runOnUiThread(() -> {
                expenses.clear();
                expenses.addAll(loadedExpenses);
                updateExpensesList();
            });
        });
    }

    // Диалог добавления или редактирования расхода
    private void showExpenseDialog(ExpenseEntity existingExpense) {

        boolean isEditing = existingExpense != null;

        LinearLayout dialogLayout = new LinearLayout(this);
        dialogLayout.setOrientation(LinearLayout.VERTICAL);
        dialogLayout.setPadding(dp(20), dp(8), dp(20), dp(4));

        EditText amountInput = new EditText(this);
        amountInput.setHint("Сумма");
        amountInput.setInputType(
                InputType.TYPE_CLASS_NUMBER |
                        InputType.TYPE_NUMBER_FLAG_DECIMAL
        );

        dialogLayout.addView(amountInput);

        TextView dateLabel = new TextView(this);
        dateLabel.setText("Дата расхода");
        dateLabel.setTextColor(colorText);
        dateLabel.setTextSize(14);
        dateLabel.setPadding(0, dp(14), 0, dp(6));

        dialogLayout.addView(dateLabel);

        Button dateButton = new Button(this);
        dateButton.setAllCaps(false);
        dateButton.setTextSize(14);
        dateButton.setTextColor(colorAccent);

        dialogLayout.addView(dateButton);

        Calendar selectedDate = Calendar.getInstance();

        if (isEditing) {
            selectedDate.setTimeInMillis(existingExpense.date);
        }

        setDateButtonText(dateButton, selectedDate);

        dateButton.setOnClickListener(v -> {

            DatePickerDialog datePickerDialog = new DatePickerDialog(
                    this,
                    (picker, year, month, dayOfMonth) -> {

                        selectedDate.set(
                                year,
                                month,
                                dayOfMonth,
                                12,
                                0,
                                0
                        );

                        selectedDate.set(Calendar.MILLISECOND, 0);

                        setDateButtonText(dateButton, selectedDate);
                    },
                    selectedDate.get(Calendar.YEAR),
                    selectedDate.get(Calendar.MONTH),
                    selectedDate.get(Calendar.DAY_OF_MONTH)
            );

            datePickerDialog.show();
        });

        EditText descriptionInput = new EditText(this);
        descriptionInput.setHint("Описание (необязательно)");
        descriptionInput.setInputType(
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );
        descriptionInput.setMinLines(2);
        descriptionInput.setMaxLines(4);
        descriptionInput.setGravity(
                android.view.Gravity.TOP | android.view.Gravity.START
        );

        LinearLayout.LayoutParams descriptionParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        descriptionParams.topMargin = dp(12);

        dialogLayout.addView(descriptionInput, descriptionParams);

        if (isEditing) {
            BigDecimal amount = BigDecimal.valueOf(existingExpense.amount, 2);

            amountInput.setText(
                    amount.toPlainString().replace('.', ',')
            );

            if (existingExpense.description != null) {
                descriptionInput.setText(existingExpense.description);
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(isEditing ? "Редактировать расход" : "Новый расход")
                .setView(dialogLayout)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null)
                .create();

        dialog.setOnShowListener(dialogInterface -> {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {

                        String amountText = amountInput.getText()
                                .toString()
                                .trim()
                                .replace(',', '.');

                        if (amountText.isEmpty()) {
                            amountInput.setError("Введите сумму");
                            return;
                        }

                        BigDecimal amountValue;

                        try {
                            amountValue = new BigDecimal(amountText)
                                    .setScale(2, RoundingMode.HALF_UP);
                        } catch (NumberFormatException e) {
                            amountInput.setError("Некорректная сумма");
                            return;
                        }

                        if (amountValue.compareTo(BigDecimal.ZERO) <= 0) {
                            amountInput.setError("Сумма должна быть больше нуля");
                            return;
                        }

                        long amountInKopecks;

                        try {
                            amountInKopecks = amountValue
                                    .movePointRight(2)
                                    .longValueExact();
                        } catch (ArithmeticException e) {
                            amountInput.setError("Слишком большая сумма");
                            return;
                        }

                        long expenseDate = selectedDate.getTimeInMillis();

                        String description = descriptionInput.getText()
                                .toString()
                                .trim();

                        if (description.isEmpty()) {
                            description = null;
                        }

                        ExpenseEntity expense;

                        if (isEditing) {
                            expense = existingExpense;
                            expense.amount = amountInKopecks;
                            expense.date = expenseDate;
                            expense.description = description;
                        } else {
                            expense = new ExpenseEntity(
                                    categoryId,
                                    amountInKopecks,
                                    expenseDate,
                                    description
                            );
                        }

                        ExpenseEntity finalExpense = expense;

                        databaseExecutor.execute(() -> {

                            if (isEditing) {
                                database.expenseDao().update(finalExpense);
                            } else {
                                database.expenseDao().insert(finalExpense);
                            }

                            runOnUiThread(() -> {
                                dialog.dismiss();
                                loadExpenses();
                            });
                        });
                    });
        });

        dialog.show();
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

            // Верхняя строка: сумма слева, дата справа
            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

            TextView amountView = new TextView(this);

            BigDecimal amount = BigDecimal.valueOf(expense.amount, 2);

            amountView.setText(
                    amount.toPlainString().replace('.', ',') + " ₽"
            );

            amountView.setTextSize(17);
            amountView.setTextColor(Color.rgb(38, 54, 75));
            amountView.setTypeface(null, Typeface.BOLD);

            LinearLayout.LayoutParams amountParams =
                    new LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1
                    );

            topRow.addView(amountView, amountParams);

            TextView dateView = new TextView(this);

            SimpleDateFormat dateFormat =
                    new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

            dateView.setText(
                    dateFormat.format(new Date(expense.date))
            );

            dateView.setTextSize(12);
            dateView.setTextColor(Color.rgb(130, 144, 163));

            topRow.addView(dateView);

            card.addView(topRow);

            // Описание
            if (expense.description != null &&
                    !expense.description.trim().isEmpty()) {

                TextView descriptionView = new TextView(this);

                descriptionView.setText(expense.description);
                descriptionView.setTextSize(13);
                descriptionView.setTextColor(Color.rgb(104, 119, 138));
                descriptionView.setMaxLines(2);
                descriptionView.setEllipsize(
                        android.text.TextUtils.TruncateAt.END
                );

                LinearLayout.LayoutParams descriptionParams =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                        );

                descriptionParams.topMargin = dp(6);

                card.addView(descriptionView, descriptionParams);

                final boolean[] expanded = {false};

                descriptionView.setOnClickListener(v -> {

                    expanded[0] = !expanded[0];

                    descriptionView.setMaxLines(
                            expanded[0] ? Integer.MAX_VALUE : 2
                    );

                    descriptionView.setEllipsize(
                            expanded[0]
                                    ? null
                                    : android.text.TextUtils.TruncateAt.END
                    );
                });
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

            card.addView(buttonsRow, buttonsParams);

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
