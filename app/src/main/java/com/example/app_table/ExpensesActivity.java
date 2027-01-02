
package com.example.app_table;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.File;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.content.ClipData;
import android.content.ClipDescription;
import android.view.DragEvent;
import android.view.Gravity;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.PopupWindow;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.AdapterView;
import android.widget.Toast;
import android.widget.TimePicker;
import android.widget.CheckBox;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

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
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExpensesActivity extends AppCompatActivity {

    private static final int REQUEST_ATTACHMENTS = 7401;
    private static final int REQUEST_SAVE_ATTACHMENT = 7402;
    private static final int REQUEST_EXPORT_EXCEL = 7403;
    private int pendingAttachmentExpenseId = -1;
    private ExpenseAttachmentEntity pendingDownloadAttachment;

    private LinearLayout expensesContainer;
    private TextView emptyExpensesMessage;
    private TextView categoryNameTitle;

    private AppDatabase database;
    private ExecutorService databaseExecutor;
    private final Handler autoSaveHandler = new Handler(Looper.getMainLooper());

    private List<ExpenseEntity> expenses = new ArrayList<>();
    private final Map<Integer, List<String>> expenseValuesForDisplay = new HashMap<>();
    private final Map<Integer, List<ExpenseAttachmentEntity>> attachmentsForDisplay = new HashMap<>();
    private final Map<Integer, List<ExpenseEntity>> childrenForDisplay = new HashMap<>();
    private final Map<Integer, Map<Integer, String>> rawFieldValues = new HashMap<>();
    private final Map<Integer, ExpenseFieldDefinitionEntity> filterFieldDefinitions = new HashMap<>();
    // Поля, в которых хотя бы в одной карточке сохранена формула.
    private final Set<Integer> formulaFieldIds = new HashSet<>();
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
    private Button addReminderButton;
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

        Button addChartButton = findViewById(R.id.addChartButton);
        if (addChartButton != null) {
            addChartButton.setOnClickListener(v -> showChartEditor(null, -1));
        }

        Button toggleFeaturesButton = findViewById(R.id.toggleFeaturesButton);
        LinearLayout featureActionsContainer = findViewById(R.id.featureActionsContainer);
        if (toggleFeaturesButton != null && featureActionsContainer != null) {
            toggleFeaturesButton.setOnClickListener(v -> {
                boolean show = featureActionsContainer.getVisibility() != View.VISIBLE;
                featureActionsContainer.setVisibility(show ? View.VISIBLE : View.GONE);
                toggleFeaturesButton.setText(show
                        ? "Дополнительные функции  ▴"
                        : "Дополнительные функции  ▾");
            });
        }

        addReminderButton = findViewById(R.id.addReminderButton);
        if (addReminderButton != null) {
            addReminderButton.setOnClickListener(v -> showRemindersDialog());
        }

        // Управление общими параметрами во вкладке «Расходы».
        Button manageConstantsButton = findViewById(R.id.manageConstantsButton);
        if (manageConstantsButton != null) {
            manageConstantsButton.setOnClickListener(v -> showConstantsDialog());
        }

        Button exportExcelButton = findViewById(R.id.exportExcelButton);
        if (exportExcelButton != null) {
            exportExcelButton.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                String safeName = categoryName == null ? "Расходы" : categoryName.replaceAll("[\\/:*?\"<>|]", "_");
                intent.putExtra(Intent.EXTRA_TITLE, safeName + ".xlsx");
                try {
                    startActivityForResult(intent, REQUEST_EXPORT_EXCEL);
                } catch (Exception e) {
                    Toast.makeText(this, "Не удалось открыть сохранение файла", Toast.LENGTH_LONG).show();
                }
            });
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
            Map<Integer, List<ExpenseEntity>> loadedChildren = new HashMap<>();
            for (ExpenseEntity item : loaded) {
                if (item.parentExpenseId != null) {
                    loadedChildren.computeIfAbsent(item.parentExpenseId, k -> new ArrayList<>()).add(item);
                }
            }
            List<ExpenseFieldDefinitionEntity> definitions =
                    database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
            Map<Integer, ExpenseFieldDefinitionEntity> definitionMap = new HashMap<>();
            for (ExpenseFieldDefinitionEntity definition : definitions) {
                definitionMap.put(definition.id, definition);
            }

            Map<Integer, List<String>> display = new HashMap<>();
            Map<Integer, Map<Integer, String>> valuesByExpense = new HashMap<>();
            Set<Integer> loadedFormulaFieldIds = new HashSet<>();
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
                        loadedFormulaFieldIds.add(value.fieldDefinitionId);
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
                formulaFieldIds.clear();
                formulaFieldIds.addAll(loadedFormulaFieldIds);
                attachmentsForDisplay.clear();
                attachmentsForDisplay.putAll(loadedAttachments);
                childrenForDisplay.clear();
                childrenForDisplay.putAll(loadedChildren);
                updateExpensesList();
            });
        });
    }

    private static class FieldInput {
        ExpenseFieldDefinitionEntity definition;
        int expenseId;
        EditText input;
        Button dateButton;
        Spinner categorySpinner;
        Calendar selectedDate;
        TextView formulaResultView;
        TextView headingLabel;
        TextView formulaModeView;
        PopupWindow autocompletePopup;
        String formulaExpression;
        String calculatedValue;
        Runnable onChanged;
    }

    // Форма расхода состоит только из пользовательских полей категории.
    private void showExpenseDialog(ExpenseEntity existingExpense) {
        boolean editing = existingExpense != null;
        databaseExecutor.execute(() -> {
            ExpenseCardTemplateEntity rootTemplate = database.expenseCardTemplateDao().getRootTemplate(categoryId);
            if (rootTemplate == null) {
                rootTemplate = new ExpenseCardTemplateEntity(categoryId, null, "Основная карточка", 0);
                rootTemplate.id = (int) database.expenseCardTemplateDao().insert(rootTemplate);
            }
            int selectedTemplateId = editing ? existingExpense.templateId : rootTemplate.id;
            // Для вложенных карточек набор полей общий для всего уровня вложенности,
            // а не для конкретного имени шаблона («День», «Ночь» и т. п.).
            if (editing) {
                FormulaRecalculator.normalizeNestedFieldScopes(database, categoryId);
            }
            int fieldScopeId = editing
                    ? FormulaRecalculator.getFieldScopeId(database, existingExpense)
                    : selectedTemplateId;
            List<ExpenseFieldDefinitionEntity> definitions = fieldScopeId != 0
                    ? database.expenseFieldDefinitionDao().getByTemplateIdAndCategoryId(fieldScopeId, categoryId)
                    : database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
            List<ExpenseFieldValueEntity> oldValues;
            ExpenseEntity expenseForDialog = existingExpense;
            if (editing) {
                oldValues = database.expenseFieldValueDao().getByExpenseId(existingExpense.id);
            } else {
                // Сразу создаём черновик в Room: незавершённый ввод не потеряется
                // при случайном закрытии приложения или диалога.
                oldValues = getFormulaTemplatesFromPreviousExpense();
                ExpenseEntity draft = new ExpenseEntity(categoryId, 0L, System.currentTimeMillis(), null);
                draft.title = "";
                draft.templateId = selectedTemplateId;
                draft.isDraft = true;
                long draftId = database.expenseDao().insert(draft);
                draft.id = (int) draftId;
                ensureNestedInstancesForParent(draft);
                expenseForDialog = draft;
                if (!oldValues.isEmpty()) {
                    List<ExpenseFieldValueEntity> draftFormulas = new ArrayList<>();
                    for (ExpenseFieldValueEntity value : oldValues) {
                        draftFormulas.add(new ExpenseFieldValueEntity(draft.id,
                                value.fieldDefinitionId, value.value,
                                value.formulaExpression, value.calculatedValue));
                    }
                    database.expenseFieldValueDao().insertAll(draftFormulas);
                }
            }
            Map<Integer, ExpenseFieldValueEntity> values = new HashMap<>();
            for (ExpenseFieldValueEntity value : oldValues) {
                values.put(value.fieldDefinitionId, value);
            }
            List<ConstantEntity> constants = database.constantDao().getAll();
            ExpenseEntity finalExpenseForDialog = expenseForDialog;
            runOnUiThread(() -> buildExpenseDialog(finalExpenseForDialog, definitions, values, constants));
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
        ExpenseCardTemplateEntity rootTemplate = database.expenseCardTemplateDao().getRootTemplate(categoryId);
        for (ExpenseEntity expense : categoryExpenses) {
            if (expense == null || expense.parentExpenseId != null
                    || (rootTemplate != null && expense.templateId != rootTemplate.id)) continue;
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

        EditText cardTitleInput = new EditText(this);
        cardTitleInput.setSingleLine(true);
        cardTitleInput.setHint("Название карточки");
        cardTitleInput.setText(existingExpense.title == null ? "" : existingExpense.title);
        cardTitleInput.setTextSize(15);
        content.addView(cardTitleInput);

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
                        oldValues.get(definition.id), constants, editing ? existingExpense.id : 0);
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
                .setTitle(existingExpense.isDraft ? "Новая карточка" : "Редактировать карточку")
                .setView(content)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null)
                .create();

        addFieldButton.setOnClickListener(v -> showCreateFieldDialog(definitions,
                fieldsContainer, fieldInputs, constants, existingExpense.id));

        // Автосохранение черновика и редактируемой карточки с небольшой задержкой.
        Runnable[] autoSaveTask = new Runnable[1];
        boolean[] completedSave = new boolean[]{false};
        Runnable scheduleAutoSave = () -> {
            if (autoSaveTask[0] != null) autoSaveHandler.removeCallbacks(autoSaveTask[0]);
            autoSaveTask[0] = () -> persistExpenseDraft(existingExpense.id,
                    cardTitleInput.getText().toString(), commentInput.getText().toString(), fieldInputs);
            autoSaveHandler.postDelayed(autoSaveTask[0], 450);
        };
        TextWatcher autoSaveWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { scheduleAutoSave.run(); }
            @Override public void afterTextChanged(Editable e) { }
        };
        cardTitleInput.addTextChangedListener(autoSaveWatcher);
        commentInput.addTextChangedListener(autoSaveWatcher);
        for (FieldInput field : fieldInputs) {
            field.onChanged = scheduleAutoSave;
            if (field.input != null) field.input.addTextChangedListener(autoSaveWatcher);
            if (field.categorySpinner != null) field.categorySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { scheduleAutoSave.run(); }
                @Override public void onNothingSelected(AdapterView<?> parent) { scheduleAutoSave.run(); }
            });
        }

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String cardTitle = cardTitleInput.getText().toString().trim();
                    if (cardTitle.isEmpty()) {
                        cardTitleInput.setError("Введите название карточки");
                        cardTitleInput.requestFocus();
                        return;
                    }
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
                        } else if ("CATEGORY".equals(field.definition.fieldType)) {
                            int selected = field.categorySpinner == null ? 0
                                    : field.categorySpinner.getSelectedItemPosition();
                            List<String> options = parseCategoryOptions(field.definition.options);
                            value = selected <= 0 || selected > options.size()
                                    ? "" : options.get(selected - 1);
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
                    expense.title = cardTitle;
                    expense.isDraft = false;
                    String comment = commentInput.getText().toString().trim();
                    expense.description = comment.isEmpty() ? null : comment;
                    completedSave[0] = true;
                    if (autoSaveTask[0] != null) autoSaveHandler.removeCallbacks(autoSaveTask[0]);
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
                        // Формула является частью определения поля соответствующего шаблона:
                        // распространяем её на все экземпляры карточек этого уровня,
                        // включая карточки под другими родителями.
                        for (ExpenseFieldValueEntity savedValue : finalValues) {
                            if (savedValue.formulaExpression != null
                                    && !savedValue.formulaExpression.trim().isEmpty()) {
                                FormulaRecalculator.synchronizeFormulaAcrossTemplate(
                                        database, expenseId, savedValue.fieldDefinitionId,
                                        savedValue.formulaExpression);
                            }
                        }
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            dialog.dismiss();
                            loadExpenses();
                        });
                    });
                }));
        dialog.setOnDismissListener(ignored -> {
            if (autoSaveTask[0] != null) autoSaveHandler.removeCallbacks(autoSaveTask[0]);
            if (!completedSave[0]) {
                persistExpenseDraft(existingExpense.id, cardTitleInput.getText().toString(),
                        commentInput.getText().toString(), fieldInputs);
                databaseExecutor.execute(() -> runOnUiThread(this::loadExpenses));
            }
        });
        dialog.show();
    }

    private void persistExpenseDraft(int expenseId, String title, String comment,
                                     List<FieldInput> fieldInputs) {
        // Снимок UI формируется на главном потоке, запись в Room — в databaseExecutor.
        List<ExpenseFieldValueEntity> snapshot = new ArrayList<>();
        for (FieldInput field : fieldInputs) {
            String value = "";
            String formula = null;
            String calculated = null;
            if ("DATE".equals(field.definition.fieldType)) {
                if (field.selectedDate != null) value = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(field.selectedDate.getTime());
            } else if ("CATEGORY".equals(field.definition.fieldType)) {
                List<String> options = parseCategoryOptions(field.definition.options);
                int selected = field.categorySpinner == null ? 0 : field.categorySpinner.getSelectedItemPosition();
                if (selected > 0 && selected <= options.size()) value = options.get(selected - 1);
            } else if (field.input != null) {
                value = field.input.getText().toString().trim();
                if (value.startsWith("=")) {
                    formula = value;
                    calculated = field.calculatedValue;
                }
            }
            if (!value.isEmpty()) snapshot.add(new ExpenseFieldValueEntity(
                    expenseId, field.definition.id, value, formula, calculated));
        }
        String safeTitle = title == null ? "" : title.trim();
        String safeComment = comment == null || comment.trim().isEmpty() ? null : comment.trim();
        databaseExecutor.execute(() -> {
            ExpenseEntity entity = database.expenseDao().getById(expenseId);
            if (entity == null) return;
            entity.title = safeTitle;
            entity.description = safeComment;
            database.expenseDao().update(entity);
            database.expenseFieldValueDao().deleteByExpenseId(expenseId);
            if (!snapshot.isEmpty()) database.expenseFieldValueDao().insertAll(snapshot);
            // Автосохранение должно соблюдать те же правила общих формул,
            // что и кнопка «Сохранить».
            for (ExpenseFieldValueEntity savedValue : snapshot) {
                if (savedValue.formulaExpression != null
                        && !savedValue.formulaExpression.trim().isEmpty()) {
                    FormulaRecalculator.synchronizeFormulaAcrossTemplate(
                            database, expenseId, savedValue.fieldDefinitionId,
                            savedValue.formulaExpression);
                }
            }
            FormulaRecalculator.recalculateAll(database);
        });
    }

    private void showRenameExpenseDialog(ExpenseEntity expense) {
        LinearLayout dialogContent = new LinearLayout(this);
        dialogContent.setOrientation(LinearLayout.VERTICAL);
        // Поле выравнивается по содержимому диалога; слева немного меньше отступ.
        dialogContent.setPadding(dp(16), dp(8), dp(24), 0);

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Введите название");
        input.setText(expense.title == null ? "" : expense.title);
        input.setSelection(input.length());
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = dp(4);
        dialogContent.addView(input, inputParams);

        new AlertDialog.Builder(this)
                .setTitle("Переименовать карточку")
                .setView(dialogContent)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    String newTitle = input.getText().toString().trim();
                    if (newTitle.isEmpty()) {
                        Toast.makeText(this, "Название не может быть пустым", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    databaseExecutor.execute(() -> {
                        ExpenseEntity fresh = database.expenseDao().getById(expense.id);
                        if (fresh != null && fresh.parentExpenseId != null) {
                            ExpenseEntity parent = database.expenseDao().getById(fresh.parentExpenseId);
                            ExpenseCardTemplateEntity duplicate = parent == null ? null
                                    : database.expenseCardTemplateDao().findByName(
                                            categoryId, parent.templateId, newTitle);
                            if (duplicate != null && duplicate.id != fresh.templateId) {
                                runOnUiThread(() -> Toast.makeText(this,
                                        "У этого родителя уже есть вложенная карточка с таким названием",
                                        Toast.LENGTH_LONG).show());
                                return;
                            }
                        }
                        if (fresh != null) {
                            fresh.title = newTitle;
                            database.expenseDao().update(fresh);
                            if (fresh.parentExpenseId != null) {
                                ExpenseCardTemplateEntity template = database.expenseCardTemplateDao().getById(fresh.templateId);
                                if (template != null) {
                                    String oldTemplateName = template.name;
                                    template.name = newTitle;
                                    database.expenseCardTemplateDao().update(template);
                                    FormulaRecalculator.renameCardReferences(database, categoryId,
                                            oldTemplateName, newTitle);
                                    for (ExpenseEntity sibling : database.expenseDao().getByTemplateId(fresh.templateId)) {
                                        sibling.title = newTitle;
                                        database.expenseDao().update(sibling);
                                    }
                                }
                            }
                        }
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(this::loadExpenses);
                    });
                }).show();
    }

    private void addFieldInput(LinearLayout container, List<FieldInput> inputs,
                               ExpenseFieldDefinitionEntity definition,
                               ExpenseFieldValueEntity savedValue,
                               List<ConstantEntity> constants,
                               int expenseId) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(247, 249, 252));
        bg.setCornerRadius(dp(10));
        block.setBackground(bg);
        View fieldInsertBefore = new View(this);
        fieldInsertBefore.setBackgroundColor(colorAccent);
        fieldInsertBefore.setVisibility(View.GONE);
        block.addView(fieldInsertBefore, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blockParams.bottomMargin = dp(8);
        container.addView(block, blockParams);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView dragHandle = new TextView(this);
        dragHandle.setText("⠿");
        dragHandle.setTextSize(20);
        dragHandle.setTextColor(colorSecondary);
        dragHandle.setGravity(android.view.Gravity.CENTER);
        dragHandle.setContentDescription("Удерживайте, чтобы переместить поле");
        heading.addView(dragHandle, new LinearLayout.LayoutParams(dp(30), dp(34)));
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
        field.expenseId = expenseId;
        field.headingLabel = label;
        editField.setOnClickListener(v -> showEditFieldDialog(definition, label, inputs, expenseId));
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
                            if (field.onChanged != null) field.onChanged.run();
                        },
                        initial.get(Calendar.YEAR),
                        initial.get(Calendar.MONTH),
                        initial.get(Calendar.DAY_OF_MONTH)
                );
                datePickerDialog.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Очистить",
                        (picker, which) -> {
                            field.selectedDate = null;
                            date.setText("Выбрать дату (необязательно)");
                            if (field.onChanged != null) field.onChanged.run();
                        });
                datePickerDialog.show();
            });
            block.addView(date);
        } else if ("CATEGORY".equals(definition.fieldType)) {
            Spinner categorySpinner = new Spinner(this);
            List<String> options = parseCategoryOptions(definition.options);
            List<String> labels = new ArrayList<>();
            labels.add("Выберите категорию");
            labels.addAll(options);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            categorySpinner.setAdapter(adapter);
            String saved = savedValue == null ? null : savedValue.value;
            int selected = 0;
            if (saved != null) {
                int index = options.indexOf(saved);
                if (index >= 0) selected = index + 1;
            }
            categorySpinner.setSelection(selected);
            field.categorySpinner = categorySpinner;
            block.addView(categorySpinner);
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
                    .setMessage("Начните значение со знака =. Для подстановки поля или параметры введите [ и выберите вариант из списка.\n\nПример: = [Количество] * [Тариф]\n\nПоддерживаются +, -, *, / и скобки.")
                    .setPositiveButton("Понятно", null)
                    .show());

            TextView formulaMode = new TextView(this);
            formulaMode.setText("РЕЖИМ ФОРМУЛЫ · введите [ для выбора поля или параметра");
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
        View fieldInsertAfter = new View(this);
        fieldInsertAfter.setBackgroundColor(colorAccent);
        fieldInsertAfter.setVisibility(View.GONE);
        block.addView(fieldInsertAfter, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));
        inputs.add(field);

        // Перетаскивание запускается с явной ручки, чтобы жест не конфликтовал с полями ввода.
        View.OnLongClickListener startFieldDrag = v -> {
            ClipData dragData = ClipData.newPlainText(
                    "expenseFieldDefinitionId", String.valueOf(definition.id));
            Toast.makeText(this, "Перетащите поле к нужному месту. Подсветка покажет позицию вставки.",
                    Toast.LENGTH_SHORT).show();
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                block.startDragAndDrop(dragData, new View.DragShadowBuilder(block), definition.id, 0);
            } else {
                block.startDrag(dragData, new View.DragShadowBuilder(block), definition.id, 0);
            }
            return true;
        };
        // Перемещение поля можно начать удержанием всей верхней плашки,
        // включая область значка и названия (кнопки «Изменить» и «Удалить» сохраняют свои действия).
        heading.setOnLongClickListener(startFieldDrag);
        dragHandle.setOnLongClickListener(startFieldDrag);
        label.setOnLongClickListener(startFieldDrag);
        final GradientDrawable[] normalFieldBackground = {bg};
        View.OnDragListener fieldDropListener = (target, event) -> {
            int action = event.getAction();
            if (action == DragEvent.ACTION_DRAG_STARTED) {
                return event.getClipDescription() != null
                        && "expenseFieldDefinitionId".contentEquals(event.getClipDescription().getLabel());
            }
            if (action == DragEvent.ACTION_DRAG_ENTERED || action == DragEvent.ACTION_DRAG_LOCATION) {
                autoScrollDuringDrag(target, event);
                boolean insertAfter = getDragYInView(target, block, event) >= block.getHeight() / 2f;
                fieldInsertBefore.setVisibility(insertAfter ? View.GONE : View.VISIBLE);
                fieldInsertAfter.setVisibility(insertAfter ? View.VISIBLE : View.GONE);
                dragHandle.setText("⠿");
                return true;
            }
            if (action == DragEvent.ACTION_DRAG_EXITED || action == DragEvent.ACTION_DRAG_ENDED) {
                fieldInsertBefore.setVisibility(View.GONE);
                fieldInsertAfter.setVisibility(View.GONE);
                fieldInsertBefore.setVisibility(View.GONE);
                fieldInsertAfter.setVisibility(View.GONE);
                block.setBackground(normalFieldBackground[0]);
                block.setElevation(0);
                dragHandle.setText("⠿");
                return true;
            }
            if (action == DragEvent.ACTION_DROP) {
                int draggedFieldId = -1;
                try {
                    draggedFieldId = Integer.parseInt(event.getClipData().getItemAt(0).getText().toString());
                } catch (Exception ignored) { }
                boolean insertAfter = getDragYInView(target, block, event) >= block.getHeight() / 2f;
                if (draggedFieldId > 0 && draggedFieldId != definition.id) {
                    reorderExpenseFields(container, inputs, draggedFieldId, definition.id, insertAfter);
                }
                block.setBackground(normalFieldBackground[0]);
                block.setElevation(0);
                dragHandle.setText("⠿");
                return true;
            }
            return true;
        };
        setDragListenerRecursively(block, fieldDropListener);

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

    /**
     * Прокручивает ближайший ScrollView во время drag-and-drop, когда указатель
     * подходит к верхнему или нижнему краю видимой области.
     * Работает отдельно для списка карточек и для списка полей в диалоге.
     */
    private void autoScrollDuringDrag(View eventTarget, DragEvent event) {
        View current = eventTarget;
        ScrollView scrollView = null;
        while (current != null) {
            if (current instanceof ScrollView) {
                scrollView = (ScrollView) current;
                break;
            }
            android.view.ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        if (scrollView == null || scrollView.getHeight() <= 0) return;

        int[] scrollLocation = new int[2];
        int[] targetLocation = new int[2];
        scrollView.getLocationOnScreen(scrollLocation);
        eventTarget.getLocationOnScreen(targetLocation);
        float pointerScreenY = targetLocation[1] + event.getY();
        float top = scrollLocation[1];
        float bottom = top + scrollView.getHeight();
        int edge = dp(64);
        int step = dp(18);

        if (pointerScreenY < top + edge && scrollView.canScrollVertically(-1)) {
            float distance = top + edge - pointerScreenY;
            scrollView.scrollBy(0, -Math.max(dp(6), Math.min(step, (int) (distance / 2f))));
        } else if (pointerScreenY > bottom - edge && scrollView.canScrollVertically(1)) {
            float distance = pointerScreenY - (bottom - edge);
            scrollView.scrollBy(0, Math.max(dp(6), Math.min(step, (int) (distance / 2f))));
        }
    }

    private float getDragYInView(View eventTarget, View destination, DragEvent event) {
        int[] targetLocation = new int[2];
        int[] destinationLocation = new int[2];
        eventTarget.getLocationOnScreen(targetLocation);
        destination.getLocationOnScreen(destinationLocation);
        return event.getY() + targetLocation[1] - destinationLocation[1];
    }

    private void setDragListenerRecursively(View view, View.OnDragListener listener) {
        view.setOnDragListener(listener);
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setDragListenerRecursively(group.getChildAt(i), listener);
            }
        }
    }

    private void reorderExpenseFields(LinearLayout container, List<FieldInput> inputs,
                                      int draggedFieldId, int targetFieldId, boolean insertAfter) {
        int from = -1;
        int to = -1;
        for (int i = 0; i < inputs.size(); i++) {
            int id = inputs.get(i).definition.id;
            if (id == draggedFieldId) from = i;
            if (id == targetFieldId) to = i;
        }
        if (from < 0 || to < 0 || from == to
                || container.getChildCount() != inputs.size()) return;

        FieldInput moving = inputs.remove(from);
        View movingView = container.getChildAt(from);
        container.removeViewAt(from);
        if (from < to) to--;
        int insertionIndex = Math.max(0, Math.min(inputs.size(), to + (insertAfter ? 1 : 0)));
        inputs.add(insertionIndex, moving);
        container.addView(movingView, insertionIndex);

        for (int i = 0; i < inputs.size(); i++) {
            inputs.get(i).definition.sortOrder = i;
        }
        databaseExecutor.execute(() -> {
            for (FieldInput item : inputs) {
                database.expenseFieldDefinitionDao().update(item.definition);
            }
        });
        Toast.makeText(this, "Порядок полей изменён", Toast.LENGTH_SHORT).show();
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
                                     List<FieldInput> inputs, int expenseId) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);

        EditText nameInput = new EditText(this);
        nameInput.setHint("Название поля");
        nameInput.setText(definition.name);
        form.addView(nameInput);

        Spinner typeSpinner = new Spinner(this);
        String[] typeLabels = {"Текст", "Число", "Дата", "Категориальный"};
        typeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, typeLabels));
        int selectedType = "NUMBER".equals(definition.fieldType) ? 1
                : "DATE".equals(definition.fieldType) ? 2
                : "CATEGORY".equals(definition.fieldType) ? 3 : 0;
        typeSpinner.setSelection(selectedType);
        form.addView(typeSpinner);

        EditText unitInput = new EditText(this);
        unitInput.setHint("Единица измерения (необязательно)");
        unitInput.setText(definition.unit == null ? "" : definition.unit);
        form.addView(unitInput);

        LinearLayout optionsEditor = new LinearLayout(this);
        optionsEditor.setOrientation(LinearLayout.VERTICAL);
        optionsEditor.setPadding(0, dp(4), 0, dp(4));
        form.addView(optionsEditor);
        List<EditText> optionInputs = new ArrayList<>();
        Button addOptionButton = new Button(this);
        addOptionButton.setText("+ Добавить значение");
        addOptionButton.setAllCaps(false);
        addOptionButton.setTextColor(colorAccent);
        addOptionButton.setOnClickListener(v -> addCategoryOptionRow(optionsEditor, optionInputs, ""));
        optionsEditor.addView(addOptionButton);
        for (String option : parseCategoryOptions(definition.options)) {
            addCategoryOptionRow(optionsEditor, optionInputs, option);
        }

        Runnable updateTypeVisibility = () -> {
            int position = typeSpinner.getSelectedItemPosition();
            unitInput.setVisibility(position == 0 || position == 2 ? View.GONE : View.VISIBLE);
            optionsEditor.setVisibility(position == 3 ? View.VISIBLE : View.GONE);
            if (position == 0 || position == 2) unitInput.setText("");
        };
        typeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) { updateTypeVisibility.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        updateTypeVisibility.run();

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
                    int typePosition = typeSpinner.getSelectedItemPosition();
                    String newType = typePosition == 1 ? "NUMBER"
                            : typePosition == 2 ? "DATE"
                            : typePosition == 3 ? "CATEGORY" : "TEXT";
                    String options = collectCategoryOptions(optionInputs);
                    if ("CATEGORY".equals(newType) && options.isEmpty()) {
                        Toast.makeText(this, "Добавьте хотя бы одно значение", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String oldName = definition.name;
                    String oldType = definition.fieldType;
                    definition.name = newName;
                    definition.fieldType = newType;
                    String unit = unitInput.getText().toString().trim();
                    definition.unit = ("DATE".equals(newType) || "TEXT".equals(newType)
                            || unit.isEmpty()) ? null : unit;
                    definition.options = "CATEGORY".equals(newType) ? options : null;
                    databaseExecutor.execute(() -> {
                        database.expenseFieldDefinitionDao().update(definition);
                        if (oldName != null && !oldName.equals(newName)) {
                            FormulaRecalculator.renameFieldReferences(database, categoryId,
                                    oldName, newName);
                        }
                        FormulaRecalculator.recalculateAll(database);
                        Map<Integer, ExpenseFieldValueEntity> refreshedCurrentValues = new HashMap<>();
                        if (expenseId > 0) {
                            for (ExpenseFieldValueEntity value : database.expenseFieldValueDao()
                                    .getByExpenseId(expenseId)) {
                                refreshedCurrentValues.put(value.fieldDefinitionId, value);
                            }
                        }
                        runOnUiThread(() -> {
                            headingLabel.setText(definition.name + ("DATE".equals(definition.fieldType)
                                    || definition.unit == null || definition.unit.trim().isEmpty()
                                    ? "" : " (" + definition.unit + ")"));
                            // Обновляем формулы в уже открытой форме, не требуя закрывать карточку.
                            for (FieldInput currentInput : inputs) {
                                ExpenseFieldValueEntity refreshed = refreshedCurrentValues.get(
                                        currentInput.definition.id);
                                if (refreshed != null && refreshed.formulaExpression != null
                                        && currentInput.input != null) {
                                    currentInput.formulaExpression = refreshed.formulaExpression;
                                    currentInput.calculatedValue = refreshed.calculatedValue;
                                    currentInput.input.setText(refreshed.formulaExpression);
                                    currentInput.input.setSelection(currentInput.input.length());
                                    if (currentInput.formulaResultView != null) {
                                        currentInput.formulaResultView.setText("Результат: "
                                                + (refreshed.calculatedValue == null ? "—" : refreshed.calculatedValue));
                                        currentInput.formulaResultView.setVisibility(View.VISIBLE);
                                    }
                                }
                            }
                            if (!oldType.equals(definition.fieldType)) {
                                Toast.makeText(this,
                                        "Тип поля изменён. Новый элемент ввода появится при следующем открытии карточки.",
                                        Toast.LENGTH_LONG).show();
                            }
                            editDialog.dismiss();
                            loadExpenses();
                        });
                    });
                }));
        editDialog.show();
    }

    /** Добавляет редактируемую строку допустимого значения категориального поля. */
    private void addCategoryOptionRow(LinearLayout container, List<EditText> inputs, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        EditText optionInput = new EditText(this);
        optionInput.setSingleLine(true);
        optionInput.setTextSize(14);
        optionInput.setHint("Значение категории");
        optionInput.setText(value == null ? "" : value);
        row.addView(optionInput, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button deleteButton = new Button(this);
        deleteButton.setText("Удалить");
        deleteButton.setAllCaps(false);
        deleteButton.setTextSize(11);
        deleteButton.setTextColor(colorDanger);
        deleteButton.setOnClickListener(v -> {
            inputs.remove(optionInput);
            container.removeView(row);
        });
        row.addView(deleteButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)));
        int insertIndex = Math.max(0, container.getChildCount() - 1);
        container.addView(row, insertIndex);
        inputs.add(optionInput);
    }

    /** Собирает значения из редактора, убирает пустые и дубликаты. */
    private String collectCategoryOptions(List<EditText> inputs) {
        List<String> values = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (EditText input : inputs) {
            String value = input.getText().toString().trim();
            if (!value.isEmpty() && seen.add(value.toLowerCase(Locale.ROOT))) {
                values.add(value);
            }
        }
        return android.text.TextUtils.join("\n", values);
    }

    private List<String> parseCategoryOptions(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) return result;
        Set<String> seen = new HashSet<>();
        for (String line : raw.split("\\r?\\n")) {
            String option = line.trim();
            if (!option.isEmpty() && seen.add(option.toLowerCase(Locale.ROOT))) result.add(option);
        }
        return result;
    }

    private String normalizeCategoryOptions(String raw) {
        return android.text.TextUtils.join("\n", parseCategoryOptions(raw));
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
                                       List<ConstantEntity> constants,
                                       int expenseId) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText nameInput = new EditText(this);
        nameInput.setHint("Название поля");
        form.addView(nameInput);
        Spinner typeSpinner = new Spinner(this);
        String[] types = {"Текст", "Число", "Дата", "Категориальный"};
        typeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, types));
        form.addView(typeSpinner);
        EditText unitInput = new EditText(this);
        unitInput.setHint("Единица измерения (необязательно)");
        form.addView(unitInput);
        LinearLayout optionsEditor = new LinearLayout(this);
        optionsEditor.setOrientation(LinearLayout.VERTICAL);
        optionsEditor.setPadding(0, dp(4), 0, dp(4));
        form.addView(optionsEditor);
        List<EditText> optionInputs = new ArrayList<>();
        Button addOptionButton = new Button(this);
        addOptionButton.setText("+ Добавить значение");
        addOptionButton.setAllCaps(false);
        addOptionButton.setTextColor(colorAccent);
        addOptionButton.setOnClickListener(v -> addCategoryOptionRow(optionsEditor, optionInputs, ""));
        optionsEditor.addView(addOptionButton);
        Runnable updateTypeVisibility = () -> {
            int position = typeSpinner.getSelectedItemPosition();
            unitInput.setVisibility(position == 0 || position == 2 ? View.GONE : View.VISIBLE);
            optionsEditor.setVisibility(position == 3 ? View.VISIBLE : View.GONE);
            if (position == 0 || position == 2) unitInput.setText("");
        };
        typeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) { updateTypeVisibility.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        updateTypeVisibility.run();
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
                    int typePosition = typeSpinner.getSelectedItemPosition();
                    String type = typePosition == 1 ? "NUMBER"
                            : typePosition == 2 ? "DATE"
                            : typePosition == 3 ? "CATEGORY" : "TEXT";
                    String options = collectCategoryOptions(optionInputs);
                    if ("CATEGORY".equals(type) && options.isEmpty()) {
                        Toast.makeText(this, "Добавьте хотя бы одно значение", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String unit = ("DATE".equals(type) || "TEXT".equals(type))
                            ? "" : unitInput.getText().toString().trim();
                    String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-zа-я0-9]+", "_")
                            + "_" + UUID.randomUUID().toString().substring(0, 8);
                    ExpenseFieldDefinitionEntity definition = new ExpenseFieldDefinitionEntity(
                            categoryId, name, key, type, unit.isEmpty() ? null : unit,
                            false, definitions.size());
                    definition.options = "CATEGORY".equals(type) ? options : null;
                    databaseExecutor.execute(() -> {
                        ExpenseEntity owner = database.expenseDao().getById(expenseId);
                        if (owner == null) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Не удалось определить карточку для нового поля",
                                    Toast.LENGTH_LONG).show());
                            return;
                        }

                        // Корневые поля остаются привязаны к корневому шаблону.
                        // Все вложенные карточки одного уровня (включая «День» и «Ночь»)
                        // используют общий scope: -1 для первого уровня, -2 для второго и т. д.
                        FormulaRecalculator.normalizeNestedFieldScopes(database, categoryId);
                        definition.templateId = FormulaRecalculator.getFieldScopeId(database, owner);
                        definition.id = (int) database.expenseFieldDefinitionDao().insert(definition);

                        // Добавляем пустое значение для каждой карточки на этом уровне.
                        List<ExpenseEntity> sameLevelCards = FormulaRecalculator
                                .getExpensesAtSameLevel(database, owner);
                        List<ExpenseFieldValueEntity> emptyValues = new ArrayList<>();
                        for (ExpenseEntity sameLevelCard : sameLevelCards) {
                            emptyValues.add(new ExpenseFieldValueEntity(
                                    sameLevelCard.id, definition.id, "", null, null));
                        }
                        if (!emptyValues.isEmpty()) {
                            database.expenseFieldValueDao().insertAll(emptyValues);
                        }
                        FormulaRecalculator.recalculateAll(database);
                        runOnUiThread(() -> {
                            definitions.add(definition);
                            addFieldInput(fieldsContainer, inputs, definition, null, constants, expenseId);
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
        boolean customSortApplied = sortMode != null && (sortMode.contains("field_asc:") || sortMode.contains("field_desc:"));
        if (!filterRules.isEmpty() || !searchQuery.trim().isEmpty() || customSortApplied) {
            String statusText = "Найдено расходов: " + getFilteredAndSortedExpenses().size();
            status.setText(statusText);
            panel.addView(status);
            if (customSortApplied) {
                TextView sortStatus = new TextView(this);
                sortStatus.setTextSize(11);
                sortStatus.setTextColor(colorSecondary);
                sortStatus.setText(getSortDescription());
                LinearLayout.LayoutParams sortStatusParams = new LinearLayout.LayoutParams(-1, -2);
                sortStatusParams.topMargin = dp(3);
                panel.addView(sortStatus, sortStatusParams);
            }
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
            boolean numeric = "NUMBER".equals(type) || isNumericMetricField(
                    defs.get(field.getSelectedItemPosition()).id,
                    defs.get(field.getSelectedItemPosition()));
            if ("DATE".equals(type)) {
                opts.add("За период"); opts.add("Текущий месяц"); opts.add("Текущий год"); opts.add("Последние 7 дней");
            } else if (numeric) {
                opts.add("Между значениями"); opts.add("Больше"); opts.add("Меньше");
            } else { opts.add("Содержит"); opts.add("Точное совпадение"); }
            int selectedFieldId = defs.get(field.getSelectedItemPosition()).id;
            String oldCondition = old != null && old.fieldId == selectedFieldId ? old.condition : "";
            int selected = 0;
            if ("DATE".equals(type)) {
                if ("this_month".equals(oldCondition)) selected = 1;
                else if ("this_year".equals(oldCondition)) selected = 2;
                else if ("last_7_days".equals(oldCondition)) selected = 3;
            } else if (numeric) {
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
            first.setHint(numeric ? (selected == 0 ? "Минимум" : "Включительно") : "Текст");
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
                ExpenseFieldDefinitionEntity selectedDef = defs.get(field.getSelectedItemPosition());
                String type = "DATE".equals(selectedDef.fieldType) ? "DATE"
                        : (isNumericMetricField(selectedDef.id, selectedDef) ? "NUMBER" : "TEXT");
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
                    boolean numeric = "NUMBER".equals(type) || isNumericMetricField(def.id, def);
                    int c = condition.getSelectedItemPosition();
                    String cond;
                    if ("DATE".equals(type)) cond = new String[]{"date_range", "this_month", "this_year", "last_7_days"}[Math.min(c, 3)];
                    else if (numeric) cond = new String[]{"number_between", "number_min", "number_max"}[Math.min(c, 2)];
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
            first.setHint(conditionIndex == 0 ? "Минимум" : "Включительно");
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

    private String getSortDescription() {
        if (sortMode == null || sortMode.trim().isEmpty()) return "";
        List<String> descriptions = new ArrayList<>();
        for (String item : sortMode.split(";")) {
            boolean ascending = item.startsWith("field_asc:");
            boolean descending = item.startsWith("field_desc:");
            if (!ascending && !descending) continue;
            try {
                int fieldId = Integer.parseInt(item.substring(item.indexOf(':') + 1));
                ExpenseFieldDefinitionEntity definition = filterFieldDefinitions.get(fieldId);
                if (definition == null) continue;
                descriptions.add(definition.name + " — "
                        + (ascending ? "по возрастанию" : "по убыванию"));
            } catch (NumberFormatException ignored) {
                // Пропускаем повреждённый критерий сортировки.
            }
        }
        return descriptions.isEmpty() ? "" : "Сортировка: " + android.text.TextUtils.join("; ", descriptions);
    }

    private void showSortDialog() {
        List<ExpenseFieldDefinitionEntity> defs = new ArrayList<>();
        for (ExpenseFieldDefinitionEntity def : filterFieldDefinitions.values())
            if ("NUMBER".equals(def.fieldType) || "DATE".equals(def.fieldType)
                    || isNumericMetricField(def.id, def)) defs.add(def);
        java.util.Collections.sort(defs, (a, b) -> Integer.compare(a.sortOrder, b.sortOrder));
        if (defs.isEmpty()) {
            Toast.makeText(this, "Нет числовых или датовых полей для сортировки", Toast.LENGTH_SHORT).show();
            return;
        }

        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows);
        List<LinearLayout> criteria = new ArrayList<>();

        // Перестраивает списки полей: уже выбранное поле исключается из остальных строк.
        Runnable refreshFieldChoices = () -> {
            for (LinearLayout currentRow : new ArrayList<>(criteria)) {
                Spinner currentSpinner = (Spinner) currentRow.getChildAt(0);
                int currentId = -1;
                Object tag = currentRow.getTag();
                if (tag instanceof Integer) currentId = (Integer) tag;
                List<ExpenseFieldDefinitionEntity> available = new ArrayList<>();
                for (ExpenseFieldDefinitionEntity def : defs) {
                    boolean usedElsewhere = false;
                    for (LinearLayout otherRow : criteria) {
                        if (otherRow == currentRow) continue;
                        Object otherTag = otherRow.getTag();
                        if (otherTag instanceof Integer && ((Integer) otherTag) == def.id) {
                            usedElsewhere = true;
                            break;
                        }
                    }
                    if (!usedElsewhere || def.id == currentId) available.add(def);
                }
                List<String> labels = new ArrayList<>();
                int selectedPosition = 0;
                for (int i = 0; i < available.size(); i++) {
                    ExpenseFieldDefinitionEntity def = available.get(i);
                    labels.add(def.name);
                    if (def.id == currentId) selectedPosition = i;
                }
                currentRow.setTag(available.get(selectedPosition).id);
                currentSpinner.setAdapter(new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_dropdown_item, labels));
                currentSpinner.setSelection(selectedPosition);
            }
        };

        Runnable addCriterion = () -> {
            if (criteria.size() >= defs.size()) {
                Toast.makeText(this, "Все доступные поля уже добавлены", Toast.LENGTH_SHORT).show();
                return;
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Spinner fieldSpinner = new Spinner(this);
            Spinner directionSpinner = new Spinner(this);
            directionSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                    java.util.Arrays.asList("По возрастанию", "По убыванию")));
            Button remove = new Button(this);
            remove.setText("×");
            remove.setAllCaps(false);
            row.addView(fieldSpinner, new LinearLayout.LayoutParams(0, dp(48), 1));
            row.addView(directionSpinner, new LinearLayout.LayoutParams(0, dp(48), 1));
            row.addView(remove, new LinearLayout.LayoutParams(dp(48), dp(48)));
            int firstUnusedId = -1;
            for (ExpenseFieldDefinitionEntity def : defs) {
                boolean used = false;
                for (LinearLayout existing : criteria) {
                    Object existingTag = existing.getTag();
                    if (existingTag instanceof Integer && ((Integer) existingTag) == def.id) { used = true; break; }
                }
                if (!used) { firstUnusedId = def.id; break; }
            }
            row.setTag(firstUnusedId);
            criteria.add(row);
            rows.addView(row);
            refreshFieldChoices.run();
            fieldSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    Object selectedTag = row.getTag();
                    List<ExpenseFieldDefinitionEntity> available = new ArrayList<>();
                    for (ExpenseFieldDefinitionEntity def : defs) {
                        boolean usedElsewhere = false;
                        for (LinearLayout other : criteria) {
                            if (other == row) continue;
                            Object otherTag = other.getTag();
                            if (otherTag instanceof Integer && ((Integer) otherTag) == def.id) { usedElsewhere = true; break; }
                        }
                        if (!usedElsewhere) available.add(def);
                    }
                    if (position >= 0 && position < available.size()) {
                        int newId = available.get(position).id;
                        if (!(selectedTag instanceof Integer) || ((Integer) selectedTag) != newId) {
                            row.setTag(newId);
                            refreshFieldChoices.run();
                        }
                    }
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
            });
            remove.setOnClickListener(v -> {
                rows.removeView(row);
                criteria.remove(row);
                refreshFieldChoices.run();
            });
        };

        if (sortMode != null && !sortMode.isEmpty()) {
            java.util.HashSet<Integer> restoredIds = new java.util.HashSet<>();
            for (String item : sortMode.split(";")) {
                if (item.startsWith("field_asc:") || item.startsWith("field_desc:")) {
                    int id;
                    try { id = Integer.parseInt(item.substring(item.indexOf(':') + 1)); }
                    catch (Exception ignored) { continue; }
                    boolean exists = false;
                    for (ExpenseFieldDefinitionEntity def : defs) if (def.id == id) { exists = true; break; }
                    if (!exists || !restoredIds.add(id)) continue;
                    addCriterion.run();
                    LinearLayout row = criteria.get(criteria.size() - 1);
                    row.setTag(id);
                    Spinner direction = (Spinner) row.getChildAt(1);
                    direction.setSelection(item.startsWith("field_desc:") ? 1 : 0);
                    refreshFieldChoices.run();
                }
            }
        }
        if (criteria.isEmpty()) addCriterion.run();
        Button add = new Button(this);
        add.setText("+ Добавить поле сортировки");
        add.setAllCaps(false);
        box.addView(add);
        add.setOnClickListener(v -> addCriterion.run());
        new AlertDialog.Builder(this).setTitle("Сортировка").setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (dialog, which) -> {
                    List<String> selectedModes = new ArrayList<>();
                    for (LinearLayout row : criteria) {
                        Object tag = row.getTag();
                        if (!(tag instanceof Integer)) continue;
                        Spinner direction = (Spinner) row.getChildAt(1);
                        selectedModes.add((direction.getSelectedItemPosition() == 0 ? "field_asc:" : "field_desc:") + tag);
                    }
                    sortMode = android.text.TextUtils.join(";", selectedModes);
                    updateExpensesList();
                }).show();
    }

    private String effectiveFieldValue(ExpenseEntity expense, int fieldId) {
        Map<Integer,String> values=rawFieldValues.get(expense.id); return values==null?null:values.get(fieldId);
    }

    private boolean matchesRule(ExpenseEntity expense, FilterRule rule) {
        ExpenseFieldDefinitionEntity def=filterFieldDefinitions.get(rule.fieldId); if(def==null)return false;
        String value=effectiveFieldValue(expense,rule.fieldId); if(value==null)return false;
        if(rule.condition != null && rule.condition.startsWith("number_")) try {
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
            if (expense.parentExpenseId != null) continue;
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
            final String[] criteria = sortMode.split(";");
            java.util.Collections.sort(result,(a,b)->{
                for (String criterion : criteria) {
                    String[] parts = criterion.split(":");
                    if (parts.length < 2) continue;
                    boolean ascending = parts[0].equals("field_asc");
                    int fieldId;
                    try { fieldId = Integer.parseInt(parts[1]); } catch (Exception e) { continue; }
                    ExpenseFieldDefinitionEntity def = filterFieldDefinitions.get(fieldId);
                    String av = effectiveFieldValue(a, fieldId), bv = effectiveFieldValue(b, fieldId);
                    boolean emptyA = av == null || av.trim().isEmpty();
                    boolean emptyB = bv == null || bv.trim().isEmpty();
                    if (emptyA || emptyB) {
                        if (emptyA != emptyB) return emptyA ? 1 : -1;
                        continue;
                    }
                    int cmp;
                    if(def!=null&&("NUMBER".equals(def.fieldType) || isNumericMetricField(fieldId, def))) {
                        try { cmp=Double.compare(Double.parseDouble(av.trim().replace(',','.')),
                                Double.parseDouble(bv.trim().replace(',','.'))); }
                        catch(Exception e) { cmp=compareNullable(av,bv); }
                    } else if (def != null && "DATE".equals(def.fieldType)) {
                        try { cmp=Long.compare(parseDate(av),parseDate(bv)); }
                        catch(Exception e) { cmp=compareNullable(av,bv); }
                    } else cmp=compareNullable(av,bv);
                    if (cmp != 0) return ascending ? cmp : -cmp;
                }
                return 0;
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
            addAddCardButton();
            renderSavedCharts();
            return;
        }

        // Состояние сворачивания хранится отдельно для каждой карточки и категории.
        // Используем ID расхода, а не позицию в списке: сортировка и фильтры не сбивают состояние.
        SharedPreferences cardUiPreferences =
                getSharedPreferences("expense_card_ui", MODE_PRIVATE);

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
            View cardInsertBefore = new View(this);
            cardInsertBefore.setBackgroundColor(colorAccent);
            cardInsertBefore.setVisibility(View.GONE);
            card.addView(cardInsertBefore, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(4)));

            LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            cardParams.bottomMargin = dp(10);

            // Заголовок карточки и треугольник сворачивания.
            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(android.view.Gravity.CENTER_VERTICAL);

            TextView cardDragHandle = new TextView(this);
            cardDragHandle.setText("⠿");
            cardDragHandle.setTextSize(24);
            cardDragHandle.setTextColor(colorSecondary);
            cardDragHandle.setGravity(android.view.Gravity.CENTER);
            cardDragHandle.setContentDescription("Удерживайте и перетащите, чтобы переместить карточку");
            cardDragHandle.setPadding(0, 0, dp(8), 0);
            header.addView(cardDragHandle, new LinearLayout.LayoutParams(dp(34), dp(38)));

            TextView title = new TextView(this);
            String displayTitle = expense.title == null || expense.title.trim().isEmpty()
                    ? (expense.isDraft ? "Незавершённая карточка" : "Расход №" + (expenses.indexOf(expense) + 1))
                    : expense.title;
            title.setText(displayTitle);
            title.setTextSize(16);
            title.setTextColor(Color.rgb(38, 54, 75));
            title.setTypeface(null, Typeface.BOLD);
            header.addView(title, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

            TextView renameButton = new TextView(this);
            renameButton.setText("✎");
            renameButton.setTextSize(19);
            renameButton.setTextColor(colorAccent);
            renameButton.setGravity(android.view.Gravity.CENTER);
            renameButton.setContentDescription("Переименовать карточку");
            renameButton.setPadding(dp(6), 0, dp(6), 0);
            header.addView(renameButton, new LinearLayout.LayoutParams(dp(34), dp(34)));
            renameButton.setOnClickListener(v -> showRenameExpenseDialog(expense));

            card.addView(header);

            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);

            String collapsedKey = "collapsed_" + categoryId + "_" + expense.id;
            boolean initiallyCollapsed = cardUiPreferences.getBoolean(collapsedKey, false);
            content.setVisibility(initiallyCollapsed ? View.GONE : View.VISIBLE);
            Runnable toggleCard = () -> {
                boolean collapse = content.getVisibility() == View.VISIBLE;
                content.setVisibility(collapse ? View.GONE : View.VISIBLE);
                cardUiPreferences.edit().putBoolean(collapsedKey, collapse).apply();
            };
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
            View cardInsertAfter = new View(this);
            cardInsertAfter.setBackgroundColor(colorAccent);
            cardInsertAfter.setVisibility(View.GONE);
            card.addView(cardInsertAfter, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(4)));

            // Единый жест для всей карточки: короткое нажатие переключает
            // сворачивание, удержание 1.5 секунды запускает перетаскивание.
            // Карандаш переименования исключён из обработки жестов.
            Runnable startCardDrag = () -> {
                if (!filterRules.isEmpty() || (searchQuery != null && !searchQuery.trim().isEmpty())
                        || (sortMode != null && !sortMode.isEmpty() && !"date_desc".equals(sortMode))) {
                    Toast.makeText(this, "Сбросьте фильтры и сортировку для перемещения карточек", Toast.LENGTH_SHORT).show();
                    return;
                }
                ClipData dragData = ClipData.newPlainText("expenseId", String.valueOf(expense.id));
                Toast.makeText(this, "Перетащите карточку. Синяя линия покажет место вставки.", Toast.LENGTH_SHORT).show();
                if (android.os.Build.VERSION.SDK_INT >= 24) {
                    card.startDragAndDrop(dragData, new View.DragShadowBuilder(card), expense.id, 0);
                } else {
                    card.startDrag(dragData, new View.DragShadowBuilder(card), expense.id, 0);
                }
            };
            attachCardGestureRecursively(card, renameButton, cardDragHandle, toggleCard, startCardDrag);

            View.OnDragListener cardDropListener = (target, event) -> {
                int action = event.getAction();
                if (action == DragEvent.ACTION_DRAG_STARTED) {
                    return event.getClipDescription() != null
                            && "expenseId".contentEquals(event.getClipDescription().getLabel());
                }
                if (action == DragEvent.ACTION_DRAG_ENTERED || action == DragEvent.ACTION_DRAG_LOCATION) {
                    autoScrollDuringDrag(target, event);
                    boolean insertAfter = getDragYInView(target, card, event) >= card.getHeight() / 2f;
                    cardInsertBefore.setVisibility(insertAfter ? View.GONE : View.VISIBLE);
                    cardInsertAfter.setVisibility(insertAfter ? View.VISIBLE : View.GONE);
                    cardDragHandle.setText("⠿");
                    return true;
                }
                if (action == DragEvent.ACTION_DRAG_EXITED || action == DragEvent.ACTION_DRAG_ENDED) {
                    cardInsertBefore.setVisibility(View.GONE);
                    cardInsertAfter.setVisibility(View.GONE);
                    card.setBackground(cardBackground);
                    card.setElevation(dp(1));
                    if (action == DragEvent.ACTION_DRAG_ENDED) {
                        cardDragHandle.animate().cancel();
                        cardDragHandle.setScaleX(1f);
                        cardDragHandle.setScaleY(1f);
                        cardDragHandle.setBackground(null);
                        cardDragHandle.setTextColor(colorSecondary);
                        cardDragHandle.setText("⠿");
                    }
                    return true;
                }
                if (action == DragEvent.ACTION_DROP) {
                    int draggedId = -1;
                    try { draggedId = Integer.parseInt(event.getClipData().getItemAt(0).getText().toString()); }
                    catch (Exception ignored) { }
                    boolean insertAfter = getDragYInView(target, card, event) >= card.getHeight() / 2f;
                    if (draggedId > 0 && draggedId != expense.id) {
                        reorderExpenseCards(draggedId, expense.id, insertAfter);
                    }
                    card.setBackground(cardBackground);
                    card.setElevation(dp(1));
                    cardDragHandle.animate().cancel();
                    cardDragHandle.setScaleX(1f);
                    cardDragHandle.setScaleY(1f);
                    cardDragHandle.setBackground(null);
                    cardDragHandle.setTextColor(colorSecondary);
                    cardDragHandle.setText("⠿");
                    return true;
                }
                return true;
            };
            setDragListenerRecursively(card, cardDropListener);

            renderNestedCards(content, expense, 1, cardUiPreferences);
            expensesContainer.addView(card, cardParams);
        }
        // Кнопка добавления располагается после последней карточки, а не в шапке экрана.
        addAddCardButton();
        renderSavedCharts();
    }

    /** Рекурсивное отображение дочерних карточек. Каждая карточка использует шаблон своего уровня. */
    private void renderNestedCards(LinearLayout parentContainer, ExpenseEntity parentExpense,
                                   int depth, SharedPreferences preferences) {
        List<ExpenseEntity> children = childrenForDisplay.get(parentExpense.id);
        if (children != null) {
            for (ExpenseEntity child : children) {
                LinearLayout wrapper = new LinearLayout(this);
                wrapper.setOrientation(LinearLayout.VERTICAL);
                // Не наращиваем горизонтальный отступ на каждом уровне:
                // иначе после нескольких вложений полезная ширина почти исчезает.
                // Иерархию показываем рамкой и фоном, а не бесконечным сдвигом вправо.
                wrapper.setPadding(dp(9), dp(8), dp(9), dp(8));
                int[] levelColors = new int[] {
                        Color.rgb(224, 233, 245), Color.rgb(222, 235, 250),
                        Color.rgb(226, 239, 235), Color.rgb(242, 233, 220)
                };
                int levelColor = levelColors[Math.min(Math.max(depth - 1, 0), levelColors.length - 1)];
                GradientDrawable nestedBackground = new GradientDrawable();
                nestedBackground.setColor(depth % 2 == 0 ? Color.rgb(250, 252, 255) : Color.WHITE);
                nestedBackground.setCornerRadius(dp(10));
                nestedBackground.setStroke(dp(1), levelColor);
                wrapper.setBackground(nestedBackground);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                wp.leftMargin = dp(3);
                wp.rightMargin = dp(3);
                wp.topMargin = dp(7);
                parentContainer.addView(wrapper, wp);

                LinearLayout header = new LinearLayout(this);
                header.setGravity(Gravity.CENTER_VERTICAL);
                TextView nestedDragHandle = new TextView(this);
                nestedDragHandle.setText("⠿");
                nestedDragHandle.setTextSize(19);
                nestedDragHandle.setTextColor(colorSecondary);
                nestedDragHandle.setGravity(Gravity.CENTER);
                nestedDragHandle.setContentDescription("Удерживайте, чтобы переместить вложенную карточку");
                header.addView(nestedDragHandle, new LinearLayout.LayoutParams(dp(28), dp(34)));
                TextView name = new TextView(this);
                name.setText(child.title == null || child.title.trim().isEmpty() ? "Вложенная карточка" : child.title);
                name.setTextColor(Color.rgb(38, 54, 75));
                name.setTypeface(null, Typeface.BOLD);
                name.setTextSize(14);
                name.setMaxLines(2);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setPadding(dp(4), dp(2), dp(4), dp(2));
                header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                TextView edit = new TextView(this);
                edit.setText("✎"); edit.setTextSize(18); edit.setTextColor(colorAccent);
                header.addView(edit, new LinearLayout.LayoutParams(dp(34), dp(34)));
                edit.setOnClickListener(v -> showRenameExpenseDialog(child));
                wrapper.addView(header);
                nestedDragHandle.setOnLongClickListener(v -> {
                    android.content.ClipData data = android.content.ClipData.newPlainText("nestedExpenseId", String.valueOf(child.id));
                    if (android.os.Build.VERSION.SDK_INT >= 24) wrapper.startDragAndDrop(data,
                            new View.DragShadowBuilder(wrapper), child.id, 0);
                    else wrapper.startDrag(data, new View.DragShadowBuilder(wrapper), child.id, 0);
                    return true;
                });
                wrapper.setOnDragListener((target, event) -> {
                    if (event.getAction() == DragEvent.ACTION_DRAG_STARTED) {
                        return event.getClipDescription() != null
                                && "nestedExpenseId".contentEquals(event.getClipDescription().getLabel());
                    }
                    if (event.getAction() == DragEvent.ACTION_DROP) {
                        try {
                            int dragged = Integer.parseInt(event.getClipData().getItemAt(0).getText().toString());
                            reorderNestedCards(parentExpense.id, dragged, child.id,
                                    event.getY() >= wrapper.getHeight() / 2f);
                        } catch (Exception ignored) { }
                        return true;
                    }
                    return true;
                });

                LinearLayout childContent = new LinearLayout(this);
                childContent.setOrientation(LinearLayout.VERTICAL);
                String childCollapsedKey = "collapsed_" + categoryId + "_" + child.id;
                boolean childCollapsed = preferences.getBoolean(childCollapsedKey, false);
                childContent.setVisibility(childCollapsed ? View.GONE : View.VISIBLE);
                header.setOnClickListener(v -> {
                    boolean collapse = childContent.getVisibility() == View.VISIBLE;
                    childContent.setVisibility(collapse ? View.GONE : View.VISIBLE);
                    preferences.edit().putBoolean(childCollapsedKey, collapse).apply();
                });
                wrapper.addView(childContent);
                List<String> lines = expenseValuesForDisplay.get(child.id);
                if (lines != null) for (String line : lines) {
                    TextView value = new TextView(this);
                    value.setText(line); value.setTextSize(12); value.setTextColor(colorSecondary);
                    childContent.addView(value);
                }
                if (child.description != null && !child.description.trim().isEmpty()) {
                    TextView comment = new TextView(this);
                    comment.setText("Комментарий: " + child.description);
                    comment.setTextSize(12); comment.setTextColor(colorSecondary);
                    childContent.addView(comment);
                }
                List<ExpenseAttachmentEntity> childAttachments = attachmentsForDisplay.get(child.id);
                if (childAttachments != null && !childAttachments.isEmpty()) {
                    TextView files = new TextView(this);
                    files.setText("Вложения: " + childAttachments.size());
                    files.setTextColor(colorAccent);
                    files.setOnClickListener(v -> showAttachmentsDialog(child));
                    childContent.addView(files);
                }
                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                Button editButton = new Button(this);
                editButton.setText("Изменить"); editButton.setAllCaps(false); editButton.setTextSize(10);
                editButton.setOnClickListener(v -> showExpenseDialog(child));
                actions.addView(editButton, new LinearLayout.LayoutParams(0, dp(34), 1));
                Button filesButton = new Button(this);
                filesButton.setText("Файлы"); filesButton.setAllCaps(false); filesButton.setTextSize(10);
                filesButton.setOnClickListener(v -> chooseAttachments(child.id));
                actions.addView(filesButton, new LinearLayout.LayoutParams(0, dp(34), 1));
                Button delete = new Button(this);
                delete.setText("Удалить"); delete.setAllCaps(false); delete.setTextSize(10);
                delete.setOnClickListener(v -> showDeleteConfirmation(child));
                actions.addView(delete, new LinearLayout.LayoutParams(0, dp(34), 1));
                childContent.addView(actions);
                renderNestedCards(childContent, child, depth + 1, preferences);
            }
        }
        Button addChild = new Button(this);
        addChild.setText("+ Добавить вложенную карточку");
        addChild.setAllCaps(false);
        addChild.setTextColor(colorAccent);
        addChild.setTextSize(12);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(42));
        addParams.leftMargin = dp(3);
        addParams.rightMargin = dp(3);
        addParams.topMargin = dp(7);
        parentContainer.addView(addChild, addParams);
        addChild.setOnClickListener(v -> showCreateNestedCardDialog(parentExpense));
    }

    /** Создаёт все уже определённые дочерние шаблоны для нового экземпляра карточки. */
    private void ensureNestedInstancesForParent(ExpenseEntity parent) {
        List<ExpenseCardTemplateEntity> templates = database.expenseCardTemplateDao().getChildren(parent.templateId);
        for (ExpenseCardTemplateEntity template : templates) {
            ExpenseEntity child = database.expenseDao().getChildByTemplate(parent.id, template.id);
            if (child == null) {
                child = new ExpenseEntity(categoryId, 0L, System.currentTimeMillis(), null);
                child.parentExpenseId = parent.id;
                child.templateId = template.id;
                child.title = template.name;
                child.sortOrder = database.expenseDao().getChildren(parent.id).size();
                child.isDraft = false;
                child.id = (int) database.expenseDao().insert(child);
            }
            ensureNestedInstancesForParent(child);
        }
    }

    private void reorderNestedCards(int parentId, int draggedId, int targetId, boolean insertAfter) {
        databaseExecutor.execute(() -> {
            List<ExpenseEntity> ordered = database.expenseDao().getChildren(parentId);
            int from = -1, to = -1;
            for (int i = 0; i < ordered.size(); i++) {
                if (ordered.get(i).id == draggedId) from = i;
                if (ordered.get(i).id == targetId) to = i;
            }
            if (from < 0 || to < 0 || from == to) return;
            ExpenseEntity moving = ordered.remove(from);
            if (from < to) to--;
            int index = Math.max(0, Math.min(ordered.size(), to + (insertAfter ? 1 : 0)));
            ordered.add(index, moving);
            for (int i = 0; i < ordered.size(); i++) {
                ordered.get(i).sortOrder = i + 1;
                database.expenseDao().update(ordered.get(i));
            }
            runOnUiThread(this::loadExpenses);
        });
    }

    private void showCreateNestedCardDialog(ExpenseEntity parentExpense) {
        // Поле ввода размещено в отдельном контейнере с теми же боковыми
        // отступами, что и содержимое диалога, строго под его заголовком.
        LinearLayout dialogContent = new LinearLayout(this);
        dialogContent.setOrientation(LinearLayout.VERTICAL);
        dialogContent.setPadding(dp(24), dp(8), dp(24), dp(4));

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(16);
        input.setHint("Название вложенной карточки");
        input.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        dialogContent.addView(input);

        new AlertDialog.Builder(this)
                .setTitle("Новая вложенная карточка")
                .setView(dialogContent)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Создать", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) { Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show(); return; }
                    databaseExecutor.execute(() -> {
                        ExpenseCardTemplateEntity template = database.expenseCardTemplateDao()
                                .findByName(categoryId, parentExpense.templateId, name);
                        if (template == null) {
                            template = new ExpenseCardTemplateEntity(categoryId, parentExpense.templateId,
                                    name, database.expenseCardTemplateDao().getChildren(parentExpense.templateId).size());
                            template.id = (int) database.expenseCardTemplateDao().insert(template);
                        }
                        List<ExpenseEntity> sameLevelParents = database.expenseDao().getByTemplateId(parentExpense.templateId);
                        ExpenseEntity selectedChild = null;
                        for (ExpenseEntity parent : sameLevelParents) {
                            ExpenseEntity child = database.expenseDao().getChildByTemplate(parent.id, template.id);
                            if (child == null) {
                                child = new ExpenseEntity(categoryId, 0L, System.currentTimeMillis(), null);
                                child.parentExpenseId = parent.id;
                                child.templateId = template.id;
                                child.title = name;
                                child.isDraft = false;
                                child.sortOrder = database.expenseDao().getChildren(parent.id).size();
                                child.id = (int) database.expenseDao().insert(child);
                            }
                            ensureNestedInstancesForParent(child);
                            if (parent.id == parentExpense.id) selectedChild = child;
                        }
                        ExpenseEntity open = selectedChild;
                        runOnUiThread(() -> {
                            loadExpenses();
                            if (open != null) showExpenseDialog(open);
                        });
                    });
                }).show();
    }

    private void addAddCardButton() {
        Button addCardButton = new Button(this);
        addCardButton.setText("+ Добавить карточку");
        addCardButton.setAllCaps(false);
        addCardButton.setTextSize(14);
        addCardButton.setTypeface(null, Typeface.BOLD);
        addCardButton.setTextColor(Color.WHITE);
        addCardButton.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(colorAccent));
        addCardButton.setMinHeight(0);
        addCardButton.setMinimumHeight(0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        params.topMargin = dp(2);
        params.bottomMargin = dp(14);
        expensesContainer.addView(addCardButton, params);
        addCardButton.setOnClickListener(v -> showExpenseDialog(null));
    }

    private void attachCardGestureRecursively(View view, View excludedView, View dragHandle,
                                              Runnable toggleCard, Runnable startDrag) {
        // Карандаш переименования полностью исключён из жестов карточки.
        if (view == excludedView) return;

        // Долгое нажатие работает в любой области карточки, включая дочерние
        // элементы. Обычные click-listener'ы не заменяются, поэтому короткое
        // нажатие сохраняет прежнее поведение сворачивания и раскрытия.
        view.setLongClickable(true);
        view.setOnLongClickListener(v -> {
            GradientDrawable readyBackground = new GradientDrawable();
            readyBackground.setColor(Color.rgb(225, 239, 255));
            readyBackground.setCornerRadius(dp(9));
            dragHandle.setBackground(readyBackground);
            if (dragHandle instanceof TextView) {
                ((TextView) dragHandle).setTextColor(colorAccent);
            }
            dragHandle.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start();
            dragHandle.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            startDrag.run();
            // Событие долгого нажатия обработано; обычный click не должен
            // дополнительно переключить состояние карточки.
            return true;
        });

        // На пассивных областях карточки обычный тап сворачивает/раскрывает её.
        // Интерактивные элементы сохраняют собственные click-действия.
        boolean isInteractive = view instanceof android.widget.Button
                || view instanceof android.widget.EditText
                || view.isClickable();
        if (!isInteractive) {
            view.setOnClickListener(v -> toggleCard.run());
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                attachCardGestureRecursively(group.getChildAt(i), excludedView, dragHandle,
                        toggleCard, startDrag);
            }
        }
    }

    private void reorderExpenseCards(int draggedId, int targetId, boolean insertAfter) {
        databaseExecutor.execute(() -> {
            List<ExpenseEntity> ordered = database.expenseDao().getRootByCategoryId(categoryId);
            int from = -1, to = -1;
            for (int i = 0; i < ordered.size(); i++) {
                if (ordered.get(i).id == draggedId) from = i;
                if (ordered.get(i).id == targetId) to = i;
            }
            if (from < 0 || to < 0 || from == to) return;
            ExpenseEntity moving = ordered.remove(from);
            if (from < to) to--;
            int insertionIndex = Math.max(0, Math.min(ordered.size(), to + (insertAfter ? 1 : 0)));
            ordered.add(insertionIndex, moving);
            for (int i = 0; i < ordered.size(); i++) {
                ExpenseEntity item = ordered.get(i);
                item.sortOrder = i + 1;
                database.expenseDao().update(item);
            }
            runOnUiThread(this::loadExpenses);
        });
    }

    private static class ChartConfig {
        String id = java.util.UUID.randomUUID().toString();
        String compareWithId = "";
        String title;
        String type;
        int dimensionId;
        int metricId;
        int breakdownId;
        String timeGrain;
        final List<FilterRule> filters = new ArrayList<>();

        ChartConfig(String title, String type, int dimensionId, int metricId,
                    int breakdownId, String timeGrain) {
            this.title = title;
            this.type = type;
            this.dimensionId = dimensionId;
            this.metricId = metricId;
            this.breakdownId = breakdownId;
            this.timeGrain = timeGrain == null ? "" : timeGrain;
        }
    }

    private SharedPreferences chartPreferences() {
        return getSharedPreferences("expense_charts", MODE_PRIVATE);
    }

    private List<ChartConfig> readChartConfigs() {
        List<ChartConfig> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(chartPreferences().getString("category_" + categoryId, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                ChartConfig config = new ChartConfig(
                        o.optString("title", "График"), o.optString("type", "line"),
                        o.optInt("dimension", -1), o.optInt("metric", -1),
                        o.optInt("breakdown", -1), o.optString("timeGrain", "month"));
                config.id = o.optString("id", config.id);
                config.compareWithId = o.optString("compareWithId", "");
                JSONArray filters = o.optJSONArray("filters");
                if (filters != null) for (int j = 0; j < filters.length(); j++) {
                    JSONObject f = filters.optJSONObject(j);
                    if (f != null) config.filters.add(new FilterRule(f.optInt("field", -1),
                            f.optString("condition", "contains"), f.optString("v1", ""), f.optString("v2", "")));
                }
                result.add(config);
            }
        } catch (Exception ignored) { }
        return result;
    }

    private void saveChartConfigs(List<ChartConfig> configs) {
        JSONArray array = new JSONArray();
        try {
            for (ChartConfig c : configs) {
                JSONObject o = new JSONObject();
                o.put("id", c.id); o.put("compareWithId", c.compareWithId);
                o.put("title", c.title); o.put("type", c.type);
                o.put("dimension", c.dimensionId); o.put("metric", c.metricId);
                o.put("breakdown", c.breakdownId); o.put("timeGrain", c.timeGrain);
                JSONArray filters = new JSONArray();
                for (FilterRule f : c.filters) {
                    JSONObject item = new JSONObject();
                    item.put("field", f.fieldId); item.put("condition", f.condition);
                    item.put("v1", f.value1); item.put("v2", f.value2); filters.put(item);
                }
                o.put("filters", filters); array.put(o);
            }
        } catch (Exception ignored) { }
        chartPreferences().edit().putString("category_" + categoryId, array.toString()).apply();
    }

    private void renderSavedCharts() {
        List<ChartConfig> configs = readChartConfigs();
        for (int i = 0; i < configs.size(); i++) {
            final int index = i; ChartConfig config = configs.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.WHITE);
            bg.setCornerRadius(dp(14)); bg.setStroke(dp(1), 0xFFE2E7EF); card.setBackground(bg);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.bottomMargin = dp(12); expensesContainer.addView(card, cp);

            TextView title = new TextView(this); title.setText(config.title);
            title.setTextColor(colorText); title.setTextSize(16); title.setTypeface(null, Typeface.BOLD); card.addView(title);
            ExpenseFieldDefinitionEntity dimension = filterFieldDefinitions.get(config.dimensionId);
            ExpenseFieldDefinitionEntity metric = filterFieldDefinitions.get(config.metricId);
            ExpenseFieldDefinitionEntity breakdown = filterFieldDefinitions.get(config.breakdownId);
            String grain = dimension != null && "DATE".equals(dimension.fieldType) ? " · " + chartGrainLabel(config.timeGrain) : "";
            // Resolve the compared chart before using it in the subtitle and action listeners.
            ChartConfig comparedConfig = findChartById(configs, config.compareWithId);
            TextView subtitle = new TextView(this);
            subtitle.setText("Измерение: " + (dimension == null ? "не найдено" : dimension.name) + grain
                    + "\nМетрика: " + (metric == null ? "не найдена" : metric.name)
                    + "\nРазбивка: " + (config.breakdownId < 0 ? "нет" : (breakdown == null ? "не найдена" : breakdown.name))
                    + (config.filters.isEmpty() ? "" : "\nФильтры графика: " + config.filters.size())
                    + (comparedConfig == null ? "" : "\nСравнение: " + comparedConfig.title));
            subtitle.setTextColor(colorSecondary); subtitle.setTextSize(12); card.addView(subtitle);

            ChartData data = comparedConfig == null ? buildChartData(config)
                    : buildCombinedChartData(config, comparedConfig);
            ExpenseChartView chart = new ExpenseChartView(this);
            chart.setData(data.labels, data.seriesNames, data.seriesValues, "bar".equals(config.type));
            card.addView(chart, new LinearLayout.LayoutParams(-1, dp(340)));
            if (data.labels.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("Нет данных для построения графика. Проверьте заполнение измерения и метрики, а также фильтры.");
                empty.setTextColor(colorSecondary); empty.setTextSize(12); card.addView(empty);
            }
            LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL); card.addView(actions);
            Button edit = new Button(this); edit.setText("Изменить"); edit.setAllCaps(false);
            actions.addView(edit, new LinearLayout.LayoutParams(0, dp(42), 1));
            Button compare = new Button(this); compare.setText(comparedConfig == null ? "Сравнить" : "Убрать сравнение"); compare.setAllCaps(false);
            actions.addView(compare, new LinearLayout.LayoutParams(0, dp(42), 1));
            Button delete = new Button(this); delete.setText("Удалить"); delete.setAllCaps(false);
            actions.addView(delete, new LinearLayout.LayoutParams(0, dp(42), 1));
            edit.setOnClickListener(v -> showChartEditor(config, index));
            compare.setOnClickListener(v -> {
                if (comparedConfig != null) {
                    List<ChartConfig> all = readChartConfigs();
                    ChartConfig current = findChartById(all, config.id);
                    if (current != null) current.compareWithId = "";
                    saveChartConfigs(all); updateExpensesList();
                } else showChartComparisonPicker(config);
            });
            delete.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Удалить график?")
                    .setMessage("Настройки этого графика будут удалены. Сравнения с ним также будут отключены.").setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить", (d, w) -> {
                        List<ChartConfig> all = readChartConfigs();
                        String removedId = config.id;
                        for (ChartConfig item : all) if (removedId.equals(item.compareWithId)) item.compareWithId = "";
                        for (int removeIndex = all.size() - 1; removeIndex >= 0; removeIndex--) {
                            if (removedId.equals(all.get(removeIndex).id)) {
                                all.remove(removeIndex);
                            }
                        }
                        saveChartConfigs(all); updateExpensesList();
                    }).show());
        }
    }

    private static class ChartData {
        final List<String> labels = new ArrayList<>();
        final List<String> seriesNames = new ArrayList<>();
        final List<List<Double>> seriesValues = new ArrayList<>();
    }

    private ChartConfig findChartById(List<ChartConfig> configs, String id) {
        if (id == null || id.isEmpty()) return null;
        for (ChartConfig config : configs) if (id.equals(config.id)) return config;
        return null;
    }

    private boolean areChartsComparable(ChartConfig first, ChartConfig second) {
        return first != null && second != null
                && first.metricId == second.metricId
                && first.dimensionId == second.dimensionId
                && first.breakdownId == second.breakdownId
                && first.timeGrain.equals(second.timeGrain)
                && first.type.equals(second.type);
    }

    private void showChartComparisonPicker(ChartConfig current) {
        List<ChartConfig> configs = readChartConfigs();
        List<ChartConfig> compatible = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (ChartConfig candidate : configs) {
            if (!candidate.id.equals(current.id) && areChartsComparable(current, candidate)) {
                compatible.add(candidate);
                names.add(candidate.title);
            }
        }
        if (compatible.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Нет подходящих графиков")
                    .setMessage("Для сравнения нужен другой график с тем же измерением, метрикой, разбивкой и типом диаграммы. Разные метрики сравнивать нельзя.")
                    .setPositiveButton("Понятно", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Сравнить с графиком")
                .setItems(names.toArray(new String[0]), (dialog, which) -> {
                    List<ChartConfig> all = readChartConfigs();
                    ChartConfig fresh = findChartById(all, current.id);
                    if (fresh != null) fresh.compareWithId = compatible.get(which).id;
                    saveChartConfigs(all); updateExpensesList();
                }).setNegativeButton("Отмена", null).show();
    }

    private String comparisonLabelKey(String label, ChartConfig config) {
        ExpenseFieldDefinitionEntity dimension = filterFieldDefinitions.get(config.dimensionId);
        if (dimension != null && "DATE".equals(dimension.fieldType) && "month".equals(config.timeGrain)) {
            // Месяцы разных лет сопоставляются по номеру месяца.
            if (label != null && label.matches("\\d{2}\\.\\d{4}")) return label.substring(0, 2);
        }
        return label == null ? "" : label;
    }

    private String comparisonDisplayLabel(String key, ChartConfig config, String fallback) {
        ExpenseFieldDefinitionEntity dimension = filterFieldDefinitions.get(config.dimensionId);
        if (dimension != null && "DATE".equals(dimension.fieldType) && "month".equals(config.timeGrain)
                && key.matches("\\d{2}")) {
            String[] months = {"Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек"};
            int month = Integer.parseInt(key);
            if (month >= 1 && month <= 12) return months[month - 1];
        }
        return fallback;
    }

    private ChartData buildCombinedChartData(ChartConfig current, ChartConfig compared) {
        ChartData first = buildChartData(current);
        ChartData second = buildChartData(compared);
        ChartData combined = new ChartData();
        if (first.labels.isEmpty() && second.labels.isEmpty()) return combined;

        java.util.LinkedHashMap<String, String> displayLabels = new java.util.LinkedHashMap<>();
        Map<String, Integer> firstIndex = new HashMap<>();
        Map<String, Integer> secondIndex = new HashMap<>();
        for (int i = 0; i < first.labels.size(); i++) {
            String key = comparisonLabelKey(first.labels.get(i), current);
            firstIndex.put(key, i); displayLabels.put(key, comparisonDisplayLabel(key, current, first.labels.get(i)));
        }
        for (int i = 0; i < second.labels.size(); i++) {
            String key = comparisonLabelKey(second.labels.get(i), compared);
            secondIndex.put(key, i); displayLabels.putIfAbsent(key, comparisonDisplayLabel(key, current, second.labels.get(i)));
        }
        combined.labels.addAll(displayLabels.values());

        appendComparisonSeries(combined, first, firstIndex, current.title);
        appendComparisonSeries(combined, second, secondIndex, compared.title);
        return combined;
    }

    private void appendComparisonSeries(ChartData target, ChartData source,
                                        Map<String, Integer> sourceIndex, String chartTitle) {
        for (int s = 0; s < source.seriesNames.size(); s++) {
            String sourceName = source.seriesNames.get(s);
            String seriesName = "Все значения".equals(sourceName) ? chartTitle : chartTitle + " · " + sourceName;
            target.seriesNames.add(seriesName);
            List<Double> aligned = new ArrayList<>();
            for (String label : target.labels) {
                String key = label;
                // Для календарных месяцев target.labels содержит короткое имя месяца.
                String[] months = {"Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек"};
                for (int m = 0; m < months.length; m++) if (months[m].equals(label)) key = String.format(Locale.ROOT, "%02d", m + 1);
                Integer sourcePos = sourceIndex.get(key);
                List<Double> values = source.seriesValues.get(s);
                aligned.add(sourcePos != null && sourcePos < values.size() ? values.get(sourcePos) : null);
            }
            target.seriesValues.add(aligned);
        }
    }

    private String chartGrainLabel(String grain) {
        if ("day".equals(grain)) return "по дням";
        if ("year".equals(grain)) return "по годам";
        return "по месяцам";
    }

    private boolean passesChartFilters(ExpenseEntity expense, ChartConfig config) {
        // Общие фильтры экрана расходов действуют и на графики.
        for (FilterRule rule : config.filters) if (!matchesRule(expense, rule)) return false;
        return true;
    }

    private ChartData buildChartData(ChartConfig config) {
        ChartData result = new ChartData();
        ExpenseFieldDefinitionEntity dimension = filterFieldDefinitions.get(config.dimensionId);
        boolean dateDimension = dimension != null && "DATE".equals(dimension.fieldType);
        Map<String, Map<String, Double>> grouped = new java.util.TreeMap<>((a, b) -> {
            if (dateDimension) return a.compareTo(b);
            if (dimension != null && "NUMBER".equals(dimension.fieldType)) {
                try { return Double.compare(Double.parseDouble(a), Double.parseDouble(b)); } catch (Exception ignored) { }
            }
            return a.compareToIgnoreCase(b);
        });
        java.util.TreeSet<String> seriesKeys = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);

        // getFilteredAndSortedExpenses применяет глобальный поиск и все обычные фильтры.
        for (ExpenseEntity expense : getFilteredAndSortedExpenses()) {
            if (!passesChartFilters(expense, config)) continue;
            String dimensionValue = effectiveFieldValue(expense, config.dimensionId);
            String metricValue = effectiveFieldValue(expense, config.metricId);
            if (dimensionValue == null || dimensionValue.trim().isEmpty() || metricValue == null || metricValue.trim().isEmpty()) continue;
            String key = dimensionValue.trim();
            if (dateDimension) {
                try {
                    Calendar c = Calendar.getInstance(); c.setTimeInMillis(parseDate(key));
                    int y = c.get(Calendar.YEAR), m = c.get(Calendar.MONTH) + 1, d = c.get(Calendar.DAY_OF_MONTH);
                    if ("day".equals(config.timeGrain)) key = String.format(Locale.ROOT, "%04d-%02d-%02d", y, m, d);
                    else if ("year".equals(config.timeGrain)) key = String.format(Locale.ROOT, "%04d", y);
                    else key = String.format(Locale.ROOT, "%04d-%02d", y, m);
                } catch (Exception ignored) { continue; }
            }
            double number;
            try { number = Double.parseDouble(metricValue.trim().replace(',', '.')); } catch (Exception ignored) { continue; }
            String series = "Все значения";
            if (config.breakdownId >= 0) {
                series = effectiveFieldValue(expense, config.breakdownId);
                if (series == null || series.trim().isEmpty()) series = "Не указано";
                else series = series.trim();
            }
            seriesKeys.add(series);
            Map<String, Double> bySeries = grouped.get(key);
            if (bySeries == null) { bySeries = new HashMap<>(); grouped.put(key, bySeries); }
            Double old = bySeries.get(series);
            bySeries.put(series, (old == null ? 0.0 : old) + number);
        }
        if (grouped.isEmpty()) return result;
        result.seriesNames.addAll(seriesKeys);
        for (String series : result.seriesNames) result.seriesValues.add(new ArrayList<>());
        for (Map.Entry<String, Map<String, Double>> entry : grouped.entrySet()) {
            String label = entry.getKey();
            if (dateDimension) {
                if ("day".equals(config.timeGrain)) label = label.substring(8, 10) + "." + label.substring(5, 7) + "." + label.substring(0, 4);
                else if ("month".equals(config.timeGrain)) label = label.substring(5, 7) + "." + label.substring(0, 4);
            }
            result.labels.add(label);
            for (int i = 0; i < result.seriesNames.size(); i++) {
                Double value = entry.getValue().get(result.seriesNames.get(i));
                result.seriesValues.get(i).add(value);
            }
        }
        return result;
    }

    private void showChartFilterDialog(List<FilterRule> target, int editIndex, Runnable onChanged) {
        List<ExpenseFieldDefinitionEntity> defs = new ArrayList<>(filterFieldDefinitions.values());
        java.util.Collections.sort(defs, (a, b) -> Integer.compare(a.sortOrder, b.sortOrder));
        if (defs.isEmpty()) { Toast.makeText(this, "Нет пользовательских полей для фильтрации", Toast.LENGTH_SHORT).show(); return; }
        FilterRule old = editIndex >= 0 ? target.get(editIndex) : null;
        LinearLayout box = new LinearLayout(this); box.setPadding(dp(18), dp(8), dp(18), dp(4)); box.setOrientation(LinearLayout.VERTICAL);
        List<String> names = new ArrayList<>(); for (ExpenseFieldDefinitionEntity d : defs) names.add(d.name + " · " + d.fieldType);
        Spinner field = new Spinner(this); field.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names)); box.addView(field);
        Spinner condition = new Spinner(this); box.addView(condition);
        EditText first = new EditText(this), second = new EditText(this); first.setSingleLine(true); second.setSingleLine(true);
        Button date1 = new Button(this), date2 = new Button(this); date1.setText("Дата начала"); date2.setText("Дата окончания");
        box.addView(first); box.addView(second); box.addView(date1); box.addView(date2);
        if (old != null) { int pos = 0; for (int i=0;i<defs.size();i++) if(defs.get(i).id==old.fieldId)pos=i; field.setSelection(pos); }
        final int[] previousSelectedField = {old == null ? -1 : old.fieldId};
        Runnable refresh = () -> {
            ExpenseFieldDefinitionEntity def = defs.get(field.getSelectedItemPosition());
            if (previousSelectedField[0] != -1 && previousSelectedField[0] != def.id) {
                first.setText(""); second.setText(""); date1.setTag(null); date2.setTag(null);
                date1.setText("Дата начала"); date2.setText("Дата окончания");
            }
            boolean date = "DATE".equals(def.fieldType);
            boolean numeric = "NUMBER".equals(def.fieldType) || formulaFieldIds.contains(def.id);
            List<String> options = date ? java.util.Arrays.asList("За период", "Текущий месяц", "Текущий год", "Последние 7 дней")
                    : numeric ? java.util.Arrays.asList("Между значениями", "Больше", "Меньше")
                    : java.util.Arrays.asList("Содержит", "Точное совпадение");
            condition.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
            int selected = 0;
            if (old != null && old.fieldId == def.id) {
                if ("this_month".equals(old.condition)) selected=1; else if("this_year".equals(old.condition))selected=2;
                else if("last_7_days".equals(old.condition))selected=3; else if("number_min".equals(old.condition))selected=1;
                else if("number_max".equals(old.condition))selected=2; else if("exact".equals(old.condition))selected=1;
                first.setText(old.value1); second.setText(old.value2);
                if(date){ date1.setTag(old.value1); date2.setTag(old.value2); date1.setText(old.value1.isEmpty()?"Дата начала":"Дата начала: "+old.value1); date2.setText(old.value2.isEmpty()?"Дата окончания":"Дата окончания: "+old.value2); }
            }
            updateFilterInputsVisibility(date ? "DATE" : numeric ? "NUMBER" : "TEXT", selected, first, second, date1, date2);
            previousSelectedField[0] = def.id;
        };
        field.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){ public void onItemSelected(AdapterView<?> p,View v,int pos,long id){ refresh.run(); } public void onNothingSelected(AdapterView<?> p){} });
        condition.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){ public void onItemSelected(AdapterView<?> p,View v,int pos,long id){ ExpenseFieldDefinitionEntity def=defs.get(field.getSelectedItemPosition()); String t="DATE".equals(def.fieldType)?"DATE":("NUMBER".equals(def.fieldType)||formulaFieldIds.contains(def.id))?"NUMBER":"TEXT"; updateFilterInputsVisibility(t,pos,first,second,date1,date2); } public void onNothingSelected(AdapterView<?> p){} });
        refresh.run(); date1.setOnClickListener(v -> pickDate(date1,"Дата начала")); date2.setOnClickListener(v -> pickDate(date2,"Дата окончания"));
        new AlertDialog.Builder(this).setTitle(old==null?"Фильтр графика":"Изменить фильтр графика").setView(box)
                .setNegativeButton("Отмена",null).setPositiveButton("Применить",(d,w)->{
                    ExpenseFieldDefinitionEntity def=defs.get(field.getSelectedItemPosition()); boolean date="DATE".equals(def.fieldType);
                    boolean numeric="NUMBER".equals(def.fieldType)||formulaFieldIds.contains(def.id); int c=condition.getSelectedItemPosition();
                    String cond=date?new String[]{"date_range","this_month","this_year","last_7_days"}[Math.min(c,3)]
                            :numeric?new String[]{"number_between","number_min","number_max"}[Math.min(c,2)]:(c==1?"exact":"contains");
                    String v1=date?(String)date1.getTag():first.getText().toString().trim(); String v2=date?(String)date2.getTag():second.getText().toString().trim();
                    FilterRule rule=new FilterRule(def.id,cond,v1==null?"":v1,v2==null?"":v2);
                    if(editIndex>=0)target.set(editIndex,rule);else target.add(rule); onChanged.run();
                }).show();
    }

    private boolean isNumericMetricField(int fieldId, ExpenseFieldDefinitionEntity definition) {
        if ("NUMBER".equals(definition.fieldType)) return true;
        if (!formulaFieldIds.contains(fieldId)) return false;
        for (Map<Integer, String> values : rawFieldValues.values()) {
            String value = values.get(fieldId);
            if (value == null || value.trim().isEmpty()) continue;
            try { Double.parseDouble(value.trim().replace(',', '.')); return true; }
            catch (Exception ignored) { }
        }
        return false;
    }

    private void showChartEditor(ChartConfig existing, int editIndex) {
        LinearLayout root = new LinearLayout(this); root.setPadding(dp(20), dp(8), dp(20), dp(4)); root.setOrientation(LinearLayout.VERTICAL);
        EditText titleInput = new EditText(this); titleInput.setSingleLine(true); titleInput.setHint("Название графика");
        titleInput.setText(existing == null ? "Расходы" : existing.title); root.addView(titleInput);
        TextView typeLabel = new TextView(this); typeLabel.setText("Тип графика"); root.addView(typeLabel);
        Spinner typeSpinner = new Spinner(this); typeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Линейный график", "Столбчатая диаграмма"}));
        typeSpinner.setSelection(existing != null && "bar".equals(existing.type) ? 1 : 0); root.addView(typeSpinner);

        TextView dimLabel = new TextView(this); dimLabel.setText("Измерение (ось X)"); root.addView(dimLabel);
        List<String> dimNames = new ArrayList<>(); List<Integer> dimIds = new ArrayList<>();
        List<ExpenseFieldDefinitionEntity> definitions = new ArrayList<>(filterFieldDefinitions.values());
        java.util.Collections.sort(definitions,(a,b)->Integer.compare(a.sortOrder,b.sortOrder));
        for (ExpenseFieldDefinitionEntity def : definitions) if(def.isActive){dimNames.add(def.name);dimIds.add(def.id);}
        Spinner dimSpinner = new Spinner(this); dimSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, dimNames)); root.addView(dimSpinner);
        TextView grainLabel = new TextView(this); grainLabel.setText("Группировка даты"); root.addView(grainLabel);
        Spinner grainSpinner = new Spinner(this); grainSpinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"По дням","По месяцам","По годам"})); root.addView(grainSpinner);
        Runnable updateGrain = () -> { int pos=dimSpinner.getSelectedItemPosition(); boolean date=pos>=0&&pos<dimIds.size()&&"DATE".equals(filterFieldDefinitions.get(dimIds.get(pos)).fieldType); grainLabel.setVisibility(date?View.VISIBLE:View.GONE);grainSpinner.setVisibility(date?View.VISIBLE:View.GONE); };
        dimSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?>p,View v,int pos,long id){updateGrain.run();}public void onNothingSelected(AdapterView<?>p){updateGrain.run();}});

        TextView metricLabel = new TextView(this); metricLabel.setText("Метрика (ось Y)"); root.addView(metricLabel);
        List<String> metricNames=new ArrayList<>();List<Integer> metricIds=new ArrayList<>();
        for(ExpenseFieldDefinitionEntity def:definitions) if(def.isActive&&isNumericMetricField(def.id, def)){metricNames.add(def.name);metricIds.add(def.id);}
        Spinner metricSpinner=new Spinner(this);metricSpinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,metricNames));root.addView(metricSpinner);

        TextView breakdownLabel=new TextView(this);breakdownLabel.setText("Разбивка (необязательно)");root.addView(breakdownLabel);
        List<String> breakdownNames=new ArrayList<>();List<Integer> breakdownIds=new ArrayList<>();breakdownNames.add("Без разбивки");breakdownIds.add(-1);
        for(ExpenseFieldDefinitionEntity def:definitions)if(def.isActive){breakdownNames.add(def.name);breakdownIds.add(def.id);}
        Spinner breakdownSpinner=new Spinner(this);breakdownSpinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,breakdownNames));root.addView(breakdownSpinner);

        TextView filtersTitle=new TextView(this);filtersTitle.setText("Фильтры графика");filtersTitle.setTypeface(null,Typeface.BOLD);filtersTitle.setPadding(0,dp(10),0,dp(4));root.addView(filtersTitle);
        LinearLayout filterRows=new LinearLayout(this);filterRows.setOrientation(LinearLayout.VERTICAL);root.addView(filterRows);
        List<FilterRule> chartFilters=new ArrayList<>();if(existing!=null)for(FilterRule f:existing.filters)chartFilters.add(new FilterRule(f.fieldId,f.condition,f.value1,f.value2));
        Runnable refreshFilters=()->{
            filterRows.removeAllViews();
            for(int i=0;i<chartFilters.size();i++){final int idx=i;FilterRule f=chartFilters.get(i);ExpenseFieldDefinitionEntity def=filterFieldDefinitions.get(f.fieldId);
                LinearLayout filterRow=new LinearLayout(this);filterRow.setOrientation(LinearLayout.HORIZONTAL);filterRows.addView(filterRow);
                TextView summary=new TextView(this);summary.setText((def==null?"Поле удалено":def.name)+" · "+conditionLabel(f));summary.setTextColor(colorText);summary.setTextSize(13);summary.setGravity(android.view.Gravity.CENTER_VERTICAL);summary.setPadding(dp(4),0,dp(4),0);
                filterRow.addView(summary,new LinearLayout.LayoutParams(0,dp(44),1));
                Button editRule=new Button(this);editRule.setAllCaps(false);editRule.setText("Изменить");filterRow.addView(editRule);
                Button deleteRule=new Button(this);deleteRule.setAllCaps(false);deleteRule.setText("Удалить");filterRow.addView(deleteRule);
                editRule.setOnClickListener(v->showChartFilterDialog(chartFilters,idx,refreshFiltersHolder[0]));
                deleteRule.setOnClickListener(v->{chartFilters.remove(idx);refreshFiltersHolder[0].run();});
            }
        };
        refreshFiltersHolder[0]=refreshFilters;
        Button addFilter=new Button(this);addFilter.setText("+ Добавить фильтр");addFilter.setAllCaps(false);root.addView(addFilter);
        addFilter.setOnClickListener(v->showChartFilterDialog(chartFilters,-1,refreshFilters));
        refreshFilters.run();

        if(existing!=null){int p=dimIds.indexOf(existing.dimensionId);if(p>=0)dimSpinner.setSelection(p);p=metricIds.indexOf(existing.metricId);if(p>=0)metricSpinner.setSelection(p);p=breakdownIds.indexOf(existing.breakdownId);if(p>=0)breakdownSpinner.setSelection(p);grainSpinner.setSelection("day".equals(existing.timeGrain)?0:("year".equals(existing.timeGrain)?2:1));}
        updateGrain.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(existing==null?"Создать график":"Настроить график").setView(root)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(dimIds.isEmpty()){Toast.makeText(this,"Нет доступных полей для измерения",Toast.LENGTH_LONG).show();return;}
            if(metricIds.isEmpty()){Toast.makeText(this,"Нет числовых полей или полей с числовыми формулами",Toast.LENGTH_LONG).show();return;}
            if(dimSpinner.getSelectedItemPosition()<0||metricSpinner.getSelectedItemPosition()<0)return;
            int dimensionId=dimIds.get(dimSpinner.getSelectedItemPosition());ExpenseFieldDefinitionEntity selected=filterFieldDefinitions.get(dimensionId);
            String grain=selected!=null&&"DATE".equals(selected.fieldType)?(grainSpinner.getSelectedItemPosition()==0?"day":grainSpinner.getSelectedItemPosition()==2?"year":"month"):"";
            ChartConfig cfg=new ChartConfig(titleInput.getText().toString().trim().isEmpty()?"График":titleInput.getText().toString().trim(),
                    typeSpinner.getSelectedItemPosition()==1?"bar":"line",dimensionId,metricIds.get(metricSpinner.getSelectedItemPosition()),
                    breakdownIds.get(breakdownSpinner.getSelectedItemPosition()),grain);
            for(FilterRule f:chartFilters)cfg.filters.add(new FilterRule(f.fieldId,f.condition,f.value1,f.value2));
            List<ChartConfig> all=readChartConfigs();if(editIndex>=0&&editIndex<all.size())all.set(editIndex,cfg);else all.add(cfg);
            saveChartConfigs(all);dialog.dismiss();updateExpensesList();
        }));
        dialog.show();
    }

    // Holder нужен для обновления списка фильтров из вложенного диалога.
    private final Runnable[] refreshFiltersHolder = new Runnable[1];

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
        if (requestCode == REQUEST_EXPORT_EXCEL) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            Uri exportUri = data.getData();
            databaseExecutor.execute(() -> {
                try {
                    List<ExpenseEntity> exportExpenses = database.expenseDao().getByCategoryId(categoryId);
                    List<ExpenseFieldDefinitionEntity> exportFields = database.expenseFieldDefinitionDao().getByCategoryId(categoryId);
                    Map<Integer, Map<Integer, ExpenseFieldValueEntity>> exportValues = new HashMap<>();
                    for (ExpenseEntity expense : exportExpenses) {
                        Map<Integer, ExpenseFieldValueEntity> byField = new HashMap<>();
                        for (ExpenseFieldValueEntity value : database.expenseFieldValueDao().getByExpenseId(expense.id)) {
                            byField.put(value.fieldDefinitionId, value);
                        }
                        exportValues.put(expense.id, byField);
                    }
                    List<ConstantEntity> exportConstants = database.constantDao().getAll();
                    ExcelExporter.write(this, exportUri, categoryName, exportExpenses, exportFields, exportValues, exportConstants);
                    runOnUiThread(() -> Toast.makeText(this, "Экспорт в Excel завершён", Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка экспорта: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            });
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
        final AlertDialog[] attachmentsDialogRef = new AlertDialog[1];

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
                // Синий подчёркнутый текст показывает, что вложение можно открыть
                // прямо в приложении, не скачивая его отдельно.
                name.setTextColor(colorAccent);
                name.setTextSize(13);
                name.setPaintFlags(name.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                name.setMaxLines(2);
                name.setContentDescription("Просмотреть файл: " +
                        (attachment.fileName == null ? "Вложение" : attachment.fileName));
                name.setOnClickListener(v -> openAttachment(attachment));
                name.setOnLongClickListener(v -> {
                    openAttachmentExternally(attachment);
                    return true;
                });
                row.setOnClickListener(v -> openAttachment(attachment));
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
                                    // После удаления закрываем окно вложений целиком.
                                    // Повторное открытие здесь создавало второй диалог
                                    // поверх первого, из-за чего требовалось нажимать
                                    // «Закрыть» дважды.
                                    if (attachmentsDialogRef[0] != null) attachmentsDialogRef[0].dismiss();
                                    loadExpenses();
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

        AlertDialog attachmentsDialog = new AlertDialog.Builder(this)
                .setTitle("Вложения к расходу")
                .setView(content)
                .setPositiveButton("Добавить файлы", (dialog, which) -> chooseAttachments(expense.id))
                .setNegativeButton("Закрыть", null)
                .create();
        attachmentsDialogRef[0] = attachmentsDialog;
        attachmentsDialog.show();
    }

    /** Открывает вложение во встроенном просмотрщике. */
    private void openAttachment(ExpenseAttachmentEntity attachment) {
        File file = AttachmentStorage.resolve(this, attachment.relativePath);
        if (file == null || !file.isFile()) {
            Toast.makeText(this, "Файл вложения не найден", Toast.LENGTH_LONG).show();
            return;
        }
        String mime = attachment.mimeType == null ? "" : attachment.mimeType.toLowerCase(Locale.ROOT);
        if (mime.startsWith("image/")) {
            showImageAttachment(file, attachment.fileName);
        } else if ("application/pdf".equals(mime) || file.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            showPdfAttachment(file, attachment.fileName);
        } else {
            openAttachmentExternally(attachment);
        }
    }

    private void showImageAttachment(File file, String title) {
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) {
            Toast.makeText(this, "Не удалось открыть изображение", Toast.LENGTH_LONG).show();
            return;
        }
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(Color.rgb(24, 24, 24));
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.72f);
        image.setMaxHeight(maxHeight);
        new AlertDialog.Builder(this)
                .setTitle(title == null ? "Изображение" : title)
                .setView(image)
                .setPositiveButton("Открыть внешним приложением", (d, w) -> {
                    bitmap.recycle();
                    // Внешний просмотрщик получает доступ через FileProvider.
                    openAttachmentExternallyByFile(file, "image/*");
                })
                .setNegativeButton("Закрыть", (d, w) -> bitmap.recycle())
                .setOnCancelListener(d -> { if (!bitmap.isRecycled()) bitmap.recycle(); })
                .show();
    }

    /** PDF-просмотр постранично: не загружает весь документ в память. */
    private void showPdfAttachment(File file, String title) {
        ParcelFileDescriptor descriptor = null;
        PdfRenderer renderer = null;
        try {
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(descriptor);
            if (renderer.getPageCount() == 0) throw new IllegalStateException("PDF не содержит страниц");

            final ParcelFileDescriptor pdfDescriptor = descriptor;
            final PdfRenderer pdfRenderer = renderer;
            final int[] currentPage = {0};
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(8), dp(8), dp(8), dp(8));
            ImageView pageImage = new ImageView(this);
            pageImage.setAdjustViewBounds(true);
            pageImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
            pageImage.setBackgroundColor(Color.rgb(235, 235, 235));
            root.addView(pageImage, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

            TextView pageLabel = new TextView(this);
            pageLabel.setGravity(android.view.Gravity.CENTER);
            pageLabel.setPadding(0, dp(6), 0, dp(6));
            root.addView(pageLabel);

            LinearLayout controls = new LinearLayout(this);
            controls.setGravity(android.view.Gravity.CENTER);
            Button previous = new Button(this);
            previous.setText("Назад");
            previous.setAllCaps(false);
            Button next = new Button(this);
            next.setText("Далее");
            next.setAllCaps(false);
            controls.addView(previous);
            controls.addView(next);
            root.addView(controls);

            Runnable renderPage = () -> {
                PdfRenderer.Page page = null;
                try {
                    page = pdfRenderer.openPage(currentPage[0]);
                    float scale = Math.min(2.0f, Math.max(1.0f,
                            getResources().getDisplayMetrics().density));
                    int width = Math.max(1, (int) (page.getWidth() * scale));
                    int height = Math.max(1, (int) (page.getHeight() * scale));
                    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    Bitmap old = (Bitmap) pageImage.getTag();
                    pageImage.setImageBitmap(bitmap);
                    pageImage.setTag(bitmap);
                    if (old != null && !old.isRecycled()) old.recycle();
                    pageLabel.setText("Страница " + (currentPage[0] + 1) + " из " + pdfRenderer.getPageCount());
                    previous.setEnabled(currentPage[0] > 0);
                    next.setEnabled(currentPage[0] < pdfRenderer.getPageCount() - 1);
                } catch (Exception e) {
                    Toast.makeText(this, "Ошибка отображения страницы PDF", Toast.LENGTH_LONG).show();
                } finally {
                    if (page != null) page.close();
                }
            };
            previous.setOnClickListener(v -> { if (currentPage[0] > 0) { currentPage[0]--; renderPage.run(); } });
            next.setOnClickListener(v -> { if (currentPage[0] < pdfRenderer.getPageCount() - 1) { currentPage[0]++; renderPage.run(); } });
            renderPage.run();

            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle(title == null ? "PDF-документ" : title)
                    .setView(root)
                    .setPositiveButton("Открыть внешним приложением", (d, w) ->
                            openAttachmentExternallyByFile(file, "application/pdf"))
                    .setNegativeButton("Закрыть", null)
                    .create();
            dialog.setOnDismissListener(d -> {
                Bitmap last = (Bitmap) pageImage.getTag();
                if (last != null && !last.isRecycled()) last.recycle();
                pdfRenderer.close();
                try { pdfDescriptor.close(); } catch (Exception ignored) {}
            });
            dialog.show();
        } catch (Exception e) {
            try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
            try { if (descriptor != null) descriptor.close(); } catch (Exception ignored) {}
            Toast.makeText(this, "Не удалось открыть PDF: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Открывает файл внешним приложением, предоставляя только временный read-доступ. */
    private void openAttachmentExternally(ExpenseAttachmentEntity attachment) {
        File file = AttachmentStorage.resolve(this, attachment.relativePath);
        String mime = attachment.mimeType == null ? "*/*" : attachment.mimeType;
        openAttachmentExternallyByFile(file, mime);
    }

    private void openAttachmentExternallyByFile(File file, String mimeType) {
        if (file == null || !file.isFile()) {
            Toast.makeText(this, "Файл вложения не найден", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Открыть файл"));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "Нет приложения для открытия этого файла", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть файл: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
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
                        if (expense.parentExpenseId != null) {
                            // Вложенная карточка является частью общего шаблона уровня:
                            // удаляем её экземпляры у всех родителей того же шаблона.
                            List<ExpenseEntity> sameTemplate = database.expenseDao().getByTemplateId(expense.templateId);
                            for (ExpenseEntity instance : sameTemplate) deleteExpenseTree(instance);
                        } else {
                            deleteExpenseTree(expense);
                        }
                        runOnUiThread(this::loadExpenses);
                    });
                })
                .show();
    }


    /** Удаляет карточку вместе со всем её поддеревом и файлами вложений. */
    private void deleteExpenseTree(ExpenseEntity expense) {
        if (expense == null) return;
        List<ExpenseEntity> children = database.expenseDao().getChildren(expense.id);
        if (children != null) for (ExpenseEntity child : children) deleteExpenseTree(child);
        List<ExpenseAttachmentEntity> oldAttachments =
                database.expenseAttachmentDao().getByExpenseId(expense.id);
        database.expenseDao().delete(expense);
        for (ExpenseAttachmentEntity attachment : oldAttachments) {
            AttachmentStorage.delete(this, attachment.relativePath);
        }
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
        addButton.setText("+ Добавить параметр");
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
                .setTitle("Параметры")
                .setView(content)
                .setNegativeButton("Закрыть", null)
                .create();

        if (constants == null || constants.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Параметров пока нет");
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
                .setTitle("Удалить параметр?")
                .setMessage("Параметр будет удалён из общего списка.")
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
                .setTitle(existing == null ? "Новый параметр" : "Изменить параметр")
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
                                    "Параметр с таким названием уже существует"));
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

    private static final int REQUEST_POST_NOTIFICATIONS = 9101;
    private static final String REMINDERS_PREFS = "expense_reminders";
    private static final String REMINDERS_KEY = "items";

    private JSONArray readReminders() {
        try {
            return new JSONArray(getSharedPreferences(REMINDERS_PREFS, MODE_PRIVATE)
                    .getString(REMINDERS_KEY, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void writeReminders(JSONArray reminders) {
        getSharedPreferences(REMINDERS_PREFS, MODE_PRIVATE).edit()
                .putString(REMINDERS_KEY, reminders.toString()).apply();
    }

    private void showRemindersDialog() {
        JSONArray reminders = readReminders();
        final AlertDialog[] remindersDialogRef = new AlertDialog[1];
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(8), dp(16), dp(8));
        if (reminders.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("Сохранённых напоминаний пока нет");
            empty.setTextColor(colorSecondary);
            empty.setPadding(0, dp(12), 0, dp(12));
            list.addView(empty);
        }
        for (int i = 0; i < reminders.length(); i++) {
            JSONObject item = reminders.optJSONObject(i);
            if (item == null) continue;
            final int reminderId = item.optInt("id", 0);
            final long reminderTime = item.optLong("time", 0);
            final String reminderMessage = item.optString("message", "");
            final int repeatDays = item.optInt("repeatDays", 0);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.rgb(247, 249, 252));
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), Color.rgb(225, 231, 239));
            row.setBackground(bg);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(8);
            list.addView(row, rowParams);

            TextView message = new TextView(this);
            message.setText(reminderMessage);
            message.setTextColor(colorText);
            message.setTextSize(15);
            message.setTypeface(null, Typeface.BOLD);
            row.addView(message);

            TextView details = new TextView(this);
            String date = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                    .format(new Date(reminderTime));
            details.setText(date + (repeatDays > 0 ? " · Каждые " + repeatDays + " дн." : " · Однократно"));
            details.setTextColor(colorSecondary);
            details.setTextSize(13);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            detailParams.topMargin = dp(4);
            row.addView(details, detailParams);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actionsParams.topMargin = dp(4);
            row.addView(actions, actionsParams);
            Button edit = new Button(this);
            edit.setText("Изменить");
            edit.setAllCaps(false);
            actions.addView(edit, new LinearLayout.LayoutParams(0, dp(42), 1));
            Button delete = new Button(this);
            delete.setText("Удалить");
            delete.setAllCaps(false);
            actions.addView(delete, new LinearLayout.LayoutParams(0, dp(42), 1));
            edit.setOnClickListener(v -> showReminderEditor(reminderId, reminderTime,
                    reminderMessage, repeatDays));
            delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Удалить напоминание?")
                    .setMessage("Это действие нельзя отменить.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить", (d, which) -> {
                        cancelReminder(this, reminderId);
                        ReminderReceiver.removeReminder(this, reminderId);
                        // Закрываем предыдущий список и открываем только его обновлённую версию.
                        if (remindersDialogRef[0] != null && remindersDialogRef[0].isShowing()) {
                            remindersDialogRef[0].dismiss();
                        }
                        showRemindersDialog();
                    }).show());
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Напоминания")
                .setView(scroll)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("+ Добавить", (d, which) -> showReminderEditor(0, 0, "", 0))
                .create();
        remindersDialogRef[0] = dialog;
        dialog.show();
    }

    private void showAddReminderDialog() {
        showReminderEditor(0, 0, "", 0);
    }

    private void showReminderEditor(int editingId, long existingTime,
                                    String existingMessage, int existingRepeatDays) {
        Calendar selected = Calendar.getInstance();
        if (existingTime > 0) selected.setTimeInMillis(existingTime);
        else selected.add(Calendar.HOUR_OF_DAY, 1);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));

        TextView dateLabel = new TextView(this);
        dateLabel.setText("Дата напоминания");
        dateLabel.setTextColor(colorText);
        dateLabel.setTextSize(14);
        form.addView(dateLabel);
        Button dateButton = new Button(this);
        dateButton.setAllCaps(false);
        form.addView(dateButton);

        TextView timeLabel = new TextView(this);
        timeLabel.setText("Время напоминания");
        timeLabel.setTextColor(colorText);
        timeLabel.setTextSize(14);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(4);
        form.addView(timeLabel, labelParams);
        Button timeButton = new Button(this);
        timeButton.setAllCaps(false);
        form.addView(timeButton);

        TextView repeatLabel = new TextView(this);
        repeatLabel.setText("Повторять каждые N дней (0 — без повтора)");
        repeatLabel.setTextColor(colorText);
        repeatLabel.setTextSize(14);
        LinearLayout.LayoutParams repeatLabelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        repeatLabelParams.topMargin = dp(6);
        form.addView(repeatLabel, repeatLabelParams);
        EditText repeatInput = new EditText(this);
        repeatInput.setSingleLine(true);
        repeatInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        repeatInput.setHint(null);
        repeatInput.setText(existingRepeatDays > 0 ? String.valueOf(existingRepeatDays) : "0");
        LinearLayout.LayoutParams repeatInputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        repeatInputParams.topMargin = 0;
        form.addView(repeatInput, repeatInputParams);

        EditText messageInput = new EditText(this);
        messageInput.setHint("Текст уведомления");
        messageInput.setText(existingMessage);
        messageInput.setTextSize(15);
        messageInput.setMinLines(2);
        messageInput.setIncludeFontPadding(true);
        messageInput.setPadding(messageInput.getPaddingLeft(), messageInput.getPaddingTop(),
                messageInput.getPaddingRight(), dp(0));
        messageInput.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        messageInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        messageParams.topMargin = 0;
        form.addView(messageInput, messageParams);

        Runnable updateDate = () -> dateButton.setText(String.format(Locale.getDefault(),
                "%02d.%02d.%04d", selected.get(Calendar.DAY_OF_MONTH),
                selected.get(Calendar.MONTH) + 1, selected.get(Calendar.YEAR)));
        Runnable updateTime = () -> timeButton.setText(String.format(Locale.getDefault(),
                "%02d:%02d", selected.get(Calendar.HOUR_OF_DAY), selected.get(Calendar.MINUTE)));
        updateDate.run(); updateTime.run();
        dateButton.setOnClickListener(v -> new DatePickerDialog(this,
                (view, year, month, day) -> {
                    selected.set(Calendar.YEAR, year); selected.set(Calendar.MONTH, month);
                    selected.set(Calendar.DAY_OF_MONTH, day); updateDate.run();
                }, selected.get(Calendar.YEAR), selected.get(Calendar.MONTH),
                selected.get(Calendar.DAY_OF_MONTH)).show());
        timeButton.setOnClickListener(v -> new TimePickerDialog(this,
                (view, hour, minute) -> {
                    selected.set(Calendar.HOUR_OF_DAY, hour); selected.set(Calendar.MINUTE, minute);
                    selected.set(Calendar.SECOND, 0); selected.set(Calendar.MILLISECOND, 0);
                    updateTime.run();
                }, selected.get(Calendar.HOUR_OF_DAY), selected.get(Calendar.MINUTE), true).show());

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(editingId == 0 ? "Добавить напоминание" : "Изменить напоминание")
                .setView(form).setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String message = messageInput.getText().toString().trim();
                    if (message.isEmpty()) { messageInput.setError("Введите текст уведомления"); return; }
                    int repeatDays;
                    try { repeatDays = Integer.parseInt(repeatInput.getText().toString().trim()); }
                    catch (NumberFormatException e) { repeatDays = 0; }
                    if (repeatDays < 0 || repeatDays > 3650) {
                        repeatInput.setError("Введите число от 0 до 3650"); return;
                    }
                    long triggerAt = selected.getTimeInMillis();
                    if (triggerAt <= System.currentTimeMillis()) {
                        Toast.makeText(this, "Выберите дату и время в будущем", Toast.LENGTH_LONG).show(); return;
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 33
                            && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(this,
                                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS);
                    }
                    int reminderId = editingId == 0
                            ? (int) (System.currentTimeMillis() & 0x7fffffff) : editingId;
                    if (editingId != 0) cancelReminder(this, editingId);
                    saveReminder(reminderId, triggerAt, message, repeatDays);
                    scheduleReminder(this, reminderId, triggerAt, message);
                    Toast.makeText(this, "Напоминание сохранено", Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                    showRemindersDialog();
                }));
        dialog.show();
    }

    private void saveReminder(int id, long triggerAt, String message, int repeatDays) {
        JSONArray old = readReminders();
        JSONArray updated = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && item.optInt("id", -1) != id) updated.put(item);
        }
        JSONObject item = new JSONObject();
        try {
            item.put("id", id); item.put("time", triggerAt);
            item.put("message", message); item.put("repeatDays", repeatDays);
            updated.put(item); writeReminders(updated);
        } catch (JSONException ignored) { }
    }

    static void cancelReminder(Context context, int id) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) alarmManager.cancel(pendingIntent);
        pendingIntent.cancel();
    }

    static void scheduleReminder(Context context, int id, long triggerAt, String message) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.putExtra("reminder_id", id);
        intent.putExtra("reminder_message", message);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent);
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
