package com.example.app_table;

import android.app.AlertDialog;
import android.content.Intent;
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
import androidx.activity.EdgeToEdge;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CategoriesActivity extends AppCompatActivity {

    private LinearLayout categoriesContainer;
    private TextView emptyCategoriesMessage;
    private TextView objectNameTitle;

    private AppDatabase database;

    private final ExecutorService databaseExecutor =
            Executors.newSingleThreadExecutor();

    private final List<CategoryItem> categories = new ArrayList<>();

    private int objectId;
    private String objectName;

    private final int colorText = Color.rgb(23, 43, 77);
    private final int colorSecondary = Color.rgb(102, 112, 133);
    private final int colorAccent = Color.rgb(53, 106, 230);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_categories);

        View root = findViewById(R.id.categoriesRoot);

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

        database = DatabaseClient
                .getInstance(this)
                .getDatabase();

        // Получаем данные выбранного объекта
        objectId = getIntent().getIntExtra("objectId", -1);
        objectName = getIntent().getStringExtra("objectName");

        if (objectId == -1) {
            Toast.makeText(
                    this,
                    "Не удалось определить объект",
                    Toast.LENGTH_LONG
            ).show();

            finish();
            return;
        }

        if (objectName == null) {
            objectName = "Объект";
        }

        categoriesContainer = findViewById(R.id.categoriesContainer);
        emptyCategoriesMessage =
                findViewById(R.id.emptyCategoriesMessage);

        objectNameTitle = findViewById(R.id.objectNameTitle);

        objectNameTitle.setText(objectName);

        Button addCategoryButton =
                findViewById(R.id.addCategoryButton);

        addCategoryButton.setOnClickListener(v ->
                showCategoryDialog(null)
        );

        loadCategories();
    }

    // Загрузка категорий выбранного объекта
    private void loadCategories() {

        databaseExecutor.execute(() -> {

            List<ExpenseCategoryEntity> entities =
                    database.expenseCategoryDao()
                            .getByObjectId(objectId);

            List<CategoryItem> loadedCategories = new ArrayList<>();

            for (ExpenseCategoryEntity entity : entities) {

                loadedCategories.add(
                        new CategoryItem(
                                entity.id,
                                entity.name
                        )
                );
            }

            runOnUiThread(() -> {

                categories.clear();
                categories.addAll(loadedCategories);

                updateCategoriesList();
            });
        });
    }

    // Создание или редактирование категории
    private void showCategoryDialog(CategoryItem existing) {

        boolean isEditing = existing != null;

        EditText nameInput = new EditText(this);

        nameInput.setSingleLine(true);
        nameInput.setTextSize(16);
        nameInput.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        );

        if (isEditing) {
            nameInput.setText(existing.name);
        }

        int padding = dp(20);

        LinearLayout dialogLayout = new LinearLayout(this);
        dialogLayout.setOrientation(LinearLayout.VERTICAL);
        dialogLayout.setPadding(padding, dp(8), padding, 0);

        dialogLayout.addView(nameInput);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(
                        isEditing
                                ? "Редактирование категории"
                                : "Новая категория"
                )
                .setView(dialogLayout)
                .setNegativeButton("Отмена", null)
                .setPositiveButton(
                        isEditing ? "Сохранить" : "Добавить",
                        null
                )
                .create();

        dialog.setOnShowListener(ignored -> {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {

                        String name = nameInput.getText()
                                .toString()
                                .trim();

                        if (name.isEmpty()) {
                            nameInput.setError(
                                    "Введите название категории"
                            );
                            return;
                        }

                        Button saveButton =
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE);

                        saveButton.setEnabled(false);

                        databaseExecutor.execute(() -> {

                            try {

                                if (isEditing) {

                                    ExpenseCategoryEntity entity =
                                            database.expenseCategoryDao()
                                                    .getById(existing.id);

                                    if (entity == null) {
                                        throw new IllegalStateException(
                                                "Категория не найдена"
                                        );
                                    }

                                    entity.name = name;

                                    database.expenseCategoryDao()
                                            .update(entity);

                                } else {

                                    database.expenseCategoryDao().insert(
                                            new ExpenseCategoryEntity(
                                                    objectId,
                                                    name
                                            )
                                    );
                                }

                                runOnUiThread(() -> {

                                    dialog.dismiss();
                                    loadCategories();

                                    Toast.makeText(
                                            this,
                                            isEditing
                                                    ? "Категория изменена"
                                                    : "Категория добавлена",
                                            Toast.LENGTH_SHORT
                                    ).show();
                                });

                            } catch (Exception e) {

                                runOnUiThread(() -> {

                                    saveButton.setEnabled(true);

                                    Toast.makeText(
                                            this,
                                            "Ошибка сохранения: "
                                                    + e.getMessage(),
                                            Toast.LENGTH_LONG
                                    ).show();
                                });
                            }
                        });
                    });
        });

        dialog.show();
    }

    // Подтверждение удаления категории
    private void showDeleteConfirmation(CategoryItem category) {

        new AlertDialog.Builder(this)
                .setTitle("Удаление категории")
                .setMessage(
                        "Вы действительно хотите удалить категорию «"
                                + category.name
                                + "»?"
                )
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {

                    databaseExecutor.execute(() -> {

                        try {

                            ExpenseCategoryEntity entity =
                                    database.expenseCategoryDao()
                                            .getById(category.id);

                            if (entity == null) {
                                throw new IllegalStateException(
                                        "Категория не найдена"
                                );
                            }

                            database.expenseCategoryDao().delete(entity);

                            runOnUiThread(() -> {

                                loadCategories();

                                Toast.makeText(
                                        this,
                                        "Категория удалена",
                                        Toast.LENGTH_SHORT
                                ).show();
                            });

                        } catch (Exception e) {

                            runOnUiThread(() ->
                                    Toast.makeText(
                                            this,
                                            "Ошибка удаления: "
                                                    + e.getMessage(),
                                            Toast.LENGTH_LONG
                                    ).show()
                            );
                        }
                    });
                })
                .show();
    }

    // Отображение карточек категорий
    private void updateCategoriesList() {

        categoriesContainer.removeAllViews();

        categoriesContainer.addView(emptyCategoriesMessage);

        boolean isEmpty = categories.isEmpty();

        emptyCategoriesMessage.setVisibility(
                isEmpty ? View.VISIBLE : View.GONE
        );

        for (CategoryItem category : categories) {

            LinearLayout card = new LinearLayout(this);

            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(
                    dp(18),
                    dp(16),
                    dp(18),
                    dp(14)
            );

            GradientDrawable cardBackground = new GradientDrawable();

            cardBackground.setColor(Color.rgb(255, 255, 255));
            cardBackground.setCornerRadius(dp(18));
            cardBackground.setStroke(
                    dp(1),
                    Color.rgb(218, 231, 221)
            );

            card.setBackground(cardBackground);
            card.setElevation(dp(2));

            LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            cardParams.bottomMargin = dp(14);

            TextView nameView = new TextView(this);

            nameView.setText(category.name);
            nameView.setTextSize(18);
            nameView.setTextColor(colorText);
            nameView.setTypeface(null, Typeface.BOLD);

            card.addView(nameView);
            // Кнопка перехода к расходам
            Button expensesButton = new Button(this);

            expensesButton.setText("Расходы");
            expensesButton.setAllCaps(false);
            expensesButton.setTextSize(14);
            expensesButton.setTextColor(Color.WHITE);

            GradientDrawable expensesBackground = new GradientDrawable();

            expensesBackground.setColor(colorAccent);
            expensesBackground.setCornerRadius(dp(10));
            expensesBackground.setColor(Color.rgb(35, 133, 107));

            expensesButton.setBackground(expensesBackground);

            LinearLayout.LayoutParams expensesParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            expensesParams.topMargin = dp(14);

            card.addView(expensesButton, expensesParams);

            expensesButton.setOnClickListener(v -> {
                Intent intent = new Intent(
                        CategoriesActivity.this,
                        ExpensesActivity.class
                );

                intent.putExtra("categoryId", category.id);
                intent.putExtra("categoryName", category.name);

                startActivity(intent);
            });

            // Кнопка редактирования
            Button editButton = new Button(this);

            editButton.setText("Редактировать");
            editButton.setAllCaps(false);
            editButton.setTextSize(14);
            editButton.setTextColor(Color.rgb(35, 133, 107));

            GradientDrawable editBackground = new GradientDrawable();

            editBackground.setCornerRadius(dp(10));
            editBackground.setStroke(
                    dp(1),
                    Color.rgb(35, 133, 107)
            );

            editButton.setBackground(editBackground);

            LinearLayout.LayoutParams editParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            editParams.topMargin = dp(14);

            card.addView(editButton, editParams);

            editButton.setOnClickListener(v ->
                    showCategoryDialog(category)
            );

            // Кнопка удаления
            Button deleteButton = new Button(this);

            deleteButton.setText("Удалить категорию");
            deleteButton.setAllCaps(false);
            deleteButton.setTextSize(14);
            deleteButton.setTextColor(Color.rgb(220, 53, 69));

            GradientDrawable deleteBackground = new GradientDrawable();

            deleteBackground.setColor(Color.WHITE);
            deleteBackground.setCornerRadius(dp(10));
            deleteBackground.setStroke(
                    dp(1),
                    Color.rgb(220, 53, 69)
            );

            deleteButton.setBackground(deleteBackground);

            LinearLayout.LayoutParams deleteParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            deleteParams.topMargin = dp(8);

            card.addView(deleteButton, deleteParams);

            deleteButton.setOnClickListener(v ->
                    showDeleteConfirmation(category)
            );

            categoriesContainer.addView(card, cardParams);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    private static class CategoryItem {

        int id;
        String name;

        CategoryItem(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        databaseExecutor.shutdown();
    }
}