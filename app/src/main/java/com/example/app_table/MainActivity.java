package com.example.app_table;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.content.Intent;
import android.net.Uri;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private LinearLayout objectsContainer;
    private TextView emptyMessage;

    // База данных
    private AppDatabase database;

    // Отдельный поток для операций с базой
    private final ExecutorService databaseExecutor =
            Executors.newSingleThreadExecutor();

    // Список объектов, отображаемых на экране
    private final List<ExpenseObject> objects = new ArrayList<>();
    private ActivityResultLauncher<String> createBackupLauncher;
    private ActivityResultLauncher<String[]> restoreBackupLauncher;
    private final int colorText = Color.rgb(23, 43, 77);
    private final int colorSecondary = Color.rgb(102, 112, 133);
    private final int colorAccent = Color.rgb(53, 106, 230);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        database = DatabaseClient
                .getInstance(this)
                .getDatabase();

        View root = findViewById(R.id.main);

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

        // Окно сохранения резервной копии
        createBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri != null) {
                        createBackup(uri);
                    }
                }
        );

        // Окно выбора файла для восстановления
        restoreBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) {
                        showRestoreConfirmation(uri);
                    }
                }
        );
        objectsContainer = findViewById(R.id.objectsContainer);
        emptyMessage = findViewById(R.id.emptyMessage);

        // Кнопка добавления объекта
        Button addObjectButton = findViewById(R.id.addObjectButton);
        addObjectButton.setOnClickListener(v -> showObjectDialog(-1));

        // Кнопка создания резервной копии
        Button createBackupButton = findViewById(R.id.createBackupButton);

        createBackupButton.setOnClickListener(v -> {
            String fileName = "expenses_backup_"
                    + new SimpleDateFormat(
                    "yyyyMMdd_HHmmss",
                    Locale.getDefault()
            ).format(new Date())
                    + ".json";

            createBackupLauncher.launch(fileName);
        });

        // Кнопка восстановления резервной копии
        Button restoreBackupButton = findViewById(R.id.restoreBackupButton);

        restoreBackupButton.setOnClickListener(v -> {
            restoreBackupLauncher.launch(
                    new String[]{
                            "application/json",
                            "text/json",
                            "text/plain"
                    }
            );
        });

        loadObjectsFromDatabase();
    }

    // index = -1 означает создание нового объекта.
    // Любой другой index означает редактирование существующего.
    private void showObjectDialog(int index) {
        boolean isEditing = index >= 0;

        ExpenseObject existing = isEditing ? objects.get(index) : null;

        View dialogView = LayoutInflater.from(this)
                .inflate(R.layout.dialog_add_object, null);

        EditText nameInput =
                dialogView.findViewById(R.id.objectNameInput);

        LinearLayout metadataContainer =
                dialogView.findViewById(R.id.metadataContainer);

        Button addMetadataButton =
                dialogView.findViewById(R.id.addMetadataButton);

        List<MetadataInput> metadataInputs = new ArrayList<>();

        if (existing != null) {
            nameInput.setText(existing.name);

            for (MetadataField field : existing.metadata) {
                addMetadataRow(
                        metadataContainer,
                        metadataInputs,
                        field.key,
                        field.value
                );
            }
        }

        addMetadataButton.setOnClickListener(v ->
                addMetadataRow(
                        metadataContainer,
                        metadataInputs,
                        "",
                        ""
                )
        );

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(isEditing ? "Редактирование объекта" : "Новый объект")
                .setView(dialogView)
                .setNegativeButton("Отмена", null)
                .setPositiveButton(isEditing ? "Сохранить" : "Добавить", null)
                .create();

        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {
                        String name = nameInput.getText()
                                .toString().trim();

                        if (name.isEmpty()) {
                            nameInput.setError(
                                    "Введите название объекта"
                            );
                            return;
                        }

                        List<MetadataField> metadata = new ArrayList<>();

                        for (MetadataInput input : metadataInputs) {
                            String key = input.key.getText()
                                    .toString().trim();

                            String value = input.value.getText()
                                    .toString().trim();

                            if (key.isEmpty() && value.isEmpty()) {
                                continue;
                            }

                            if (key.isEmpty()) {
                                input.key.setError(
                                        "Укажите название поля"
                                );
                                return;
                            }

                            metadata.add(new MetadataField(key, value));
                        }

                        // Блокируем кнопку, чтобы пользователь не отправил
                        // несколько одинаковых запросов
                        Button saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                        saveButton.setEnabled(false);

                        databaseExecutor.execute(() -> {

                            try {
                                // Выполняем все изменения в одной транзакции
                                database.runInTransaction(() -> {

                                    if (isEditing) {
                                        List<ExpenseObjectEntity> allObjects =
                                                database.expenseObjectDao().getAll();

                                        StringBuilder debugInfo = new StringBuilder();

                                        debugInfo.append("ID объекта в интерфейсе: ")
                                                .append(existing.id)
                                                .append("\nЗаписи в БД:\n");

                                        for (ExpenseObjectEntity obj : allObjects) {
                                            debugInfo.append("ID: ")
                                                    .append(obj.id)
                                                    .append(", имя: ")
                                                    .append(obj.name)
                                                    .append("\n");
                                        }

                                        android.util.Log.d("DB_DEBUG", debugInfo.toString());
                                        // Получаем существующий объект из базы
                                        ExpenseObjectEntity entity =
                                                database.expenseObjectDao().getById(existing.id);

                                        if (entity == null) {
                                            throw new IllegalStateException(
                                                    "Объект не найден в базе данных"
                                            );
                                        }

                                        // Изменяем название
                                        entity.name = name;

                                        // Сохраняем изменения
                                        database.expenseObjectDao().update(entity);

                                        // Удаляем старые характеристики
                                        database.metadataDao()
                                                .deleteByObjectId(existing.id);

                                        // Создаём новые характеристики
                                        List<MetadataEntity> metadataEntities =
                                                new ArrayList<>();

                                        for (MetadataField field : metadata) {

                                            metadataEntities.add(
                                                    new MetadataEntity(
                                                            existing.id,
                                                            field.key,
                                                            field.value
                                                    )
                                            );
                                        }

                                        if (!metadataEntities.isEmpty()) {
                                            database.metadataDao().insertAll(metadataEntities);
                                        }

                                    } else {

                                        // Добавляем основной объект и получаем его ID
                                        long objectId = database.expenseObjectDao().insert(
                                                new ExpenseObjectEntity(name)
                                        );

                                        for (MetadataField field : metadata) {

                                            database.metadataDao().insert(
                                                    new MetadataEntity(
                                                            (int) objectId,
                                                            field.key,
                                                            field.value
                                                    )
                                            );
                                        }
                                    }
                                });

                                // После успешной транзакции обновляем интерфейс
                                runOnUiThread(() -> {

                                    if (isEditing) {

                                        existing.name = name;
                                        existing.metadata.clear();
                                        existing.metadata.addAll(metadata);

                                    } else {
                                        loadObjectsFromDatabase();
                                    }

                                    updateObjectsList();
                                    dialog.dismiss();
                                });

                            } catch (Exception e) {

                                runOnUiThread(() -> {

                                    saveButton.setEnabled(true);

                                    Toast.makeText(
                                            MainActivity.this,
                                            "Ошибка сохранения: " + e.getMessage(),
                                            Toast.LENGTH_LONG
                                    ).show();
                                });
                            }
                        });
                    });
        });

        dialog.show();
    }

    private void showDeleteConfirmation(ExpenseObject object) {

        new AlertDialog.Builder(this)
                .setTitle("Удаление объекта")
                .setMessage(
                        "Вы действительно хотите удалить объект «"
                                + object.name
                                + "»?\n\n"
                                + "Все связанные с ним характеристики также будут удалены."
                )
                .setNegativeButton("Отмена", (dialog, which) -> {
                    dialog.dismiss();
                })
                .setPositiveButton("Удалить", (dialog, which) -> {

                    databaseExecutor.execute(() -> {

                        try {
                            // Получаем объект из базы данных
                            ExpenseObjectEntity entity =
                                    database.expenseObjectDao().getById(object.id);

                            if (entity == null) {
                                throw new IllegalStateException(
                                        "Объект не найден в базе данных"
                                );
                            }

                            // Удаляем объект.
                            // Характеристики удалятся автоматически через CASCADE.
                            database.expenseObjectDao().delete(entity);

                            runOnUiThread(() -> {
                                // Удаляем объект из списка интерфейса
                                objects.remove(object);

                                // Перерисовываем карточки
                                updateObjectsList();

                                Toast.makeText(
                                        MainActivity.this,
                                        "Объект удалён",
                                        Toast.LENGTH_SHORT
                                ).show();
                            });

                        } catch (Exception e) {

                            runOnUiThread(() ->
                                    Toast.makeText(
                                            MainActivity.this,
                                            "Ошибка удаления: " + e.getMessage(),
                                            Toast.LENGTH_LONG
                                    ).show()
                            );
                        }
                    });
                })
                .show();
    }

    private void addMetadataRow(
            LinearLayout container,
            List<MetadataInput> inputs,
            String initialKey,
            String initialValue
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, 8, 0, 12);

        EditText keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setTextSize(15);
        keyInput.setTextColor(colorText);
        keyInput.setHintTextColor(Color.rgb(152, 162, 179));
        keyInput.setHint("Название поля");
        keyInput.setText(initialKey);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        EditText valueInput = new EditText(this);
        valueInput.setSingleLine(false);
        valueInput.setTextSize(15);
        valueInput.setTextColor(colorText);
        valueInput.setHintTextColor(Color.rgb(152, 162, 179));
        valueInput.setHint("Значение");
        valueInput.setText(initialValue);
        valueInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        Button removeButton = new Button(this);
        removeButton.setText("Удалить поле");
        removeButton.setAllCaps(false);
        removeButton.setTextSize(13);

        row.addView(keyInput);
        row.addView(valueInput);
        row.addView(removeButton);

        LinearLayout.LayoutParams rowParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
        rowParams.bottomMargin = dp(4);

        container.addView(row, rowParams);

        MetadataInput input = new MetadataInput(
                keyInput,
                valueInput,
                row
        );
        inputs.add(input);

        removeButton.setOnClickListener(v -> {
            container.removeView(row);
            inputs.remove(input);
        });
    }

    private void updateObjectsList() {
        objectsContainer.removeAllViews();
        objectsContainer.addView(emptyMessage, 0);

        boolean isEmpty = objects.isEmpty();
        emptyMessage.setVisibility(
                isEmpty ? View.VISIBLE : View.GONE
        );

        for (int i = 0; i < objects.size(); i++) {
            ExpenseObject object = objects.get(i);
            final int objectIndex = i;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(16), dp(18), dp(14));

            GradientDrawable cardBackground = new GradientDrawable();
            cardBackground.setColor(Color.WHITE);
            cardBackground.setCornerRadius(dp(16));
            cardBackground.setStroke(
                    dp(1),
                    Color.rgb(232, 236, 243)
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
            nameView.setText(object.name);
            nameView.setTextSize(18);
            nameView.setTextColor(colorText);
            nameView.setTypeface(null, Typeface.BOLD);
            card.addView(nameView);

            // Если дополнительные характеристики существуют
            if (!object.metadata.isEmpty()) {

                Button expandButton = new Button(this);

                expandButton.setText(
                        object.isExpanded
                                ? "Свернуть характеристики"
                                : "Развернуть характеристики"
                );

                expandButton.setAllCaps(false);
                expandButton.setTextSize(13);
                expandButton.setTextColor(colorAccent);

                expandButton.setBackgroundColor(Color.TRANSPARENT);

                LinearLayout.LayoutParams expandParams =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                dp(42)
                        );

                expandParams.topMargin = dp(6);

                card.addView(expandButton, expandParams);

                // Обработчик раскрытия и сворачивания
                expandButton.setOnClickListener(v -> {
                    object.isExpanded = !object.isExpanded;
                    updateObjectsList();
                });

                // Показываем характеристики только в раскрытом состоянии
                if (object.isExpanded) {

                    for (MetadataField field : object.metadata) {

                        LinearLayout metadataRow = new LinearLayout(this);
                        metadataRow.setOrientation(LinearLayout.VERTICAL);
                        metadataRow.setPadding(0, dp(10), 0, 0);

                        TextView keyView = new TextView(this);
                        keyView.setText(field.key);
                        keyView.setTextSize(13);
                        keyView.setTextColor(colorSecondary);

                        TextView valueView = new TextView(this);
                        valueView.setText(
                                field.value.isEmpty()
                                        ? "Не указано"
                                        : field.value
                        );
                        valueView.setTextSize(15);
                        valueView.setTextColor(colorText);

                        metadataRow.addView(keyView);
                        metadataRow.addView(valueView);

                        card.addView(metadataRow);
                    }
                }

            } else {

                TextView noMetadata = new TextView(this);
                noMetadata.setText("Дополнительная информация не указана");
                noMetadata.setTextSize(13);
                noMetadata.setTextColor(colorSecondary);
                noMetadata.setPadding(0, dp(8), 0, dp(4));

                card.addView(noMetadata);
            }

            // Кнопка перехода к категориям расходов
            Button categoriesButton = new Button(this);

            categoriesButton.setText("Категории расходов");
            categoriesButton.setAllCaps(false);
            categoriesButton.setTextSize(14);
            categoriesButton.setTextColor(Color.WHITE);

            GradientDrawable categoriesBackground = new GradientDrawable();

            categoriesBackground.setColor(colorAccent);
            categoriesBackground.setCornerRadius(dp(10));

            categoriesButton.setBackground(categoriesBackground);

            LinearLayout.LayoutParams categoriesParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            categoriesParams.topMargin = dp(16);

            card.addView(categoriesButton, categoriesParams);

            categoriesButton.setOnClickListener(v -> {

                Intent intent = new Intent(
                        MainActivity.this,
                        CategoriesActivity.class
                );

                intent.putExtra("objectId", object.id);
                intent.putExtra("objectName", object.name);

                startActivity(intent);
            });

            Button editButton = new Button(this);
            editButton.setText("Редактировать");
            editButton.setAllCaps(false);
            editButton.setTextSize(14);
            editButton.setTextColor(colorAccent);

            GradientDrawable buttonBackground = new GradientDrawable();
            buttonBackground.setColor(Color.WHITE);
            buttonBackground.setCornerRadius(dp(10));
            buttonBackground.setStroke(dp(1), colorAccent);
            editButton.setBackground(buttonBackground);

            LinearLayout.LayoutParams editParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            editParams.topMargin = dp(16);

            // Кнопка редактирования
            card.addView(editButton, editParams);

            editButton.setOnClickListener(v ->
                    showObjectDialog(objectIndex)
            );

            // Кнопка удаления
            Button deleteButton = new Button(this);
            deleteButton.setText("Удалить объект");
            deleteButton.setAllCaps(false);
            deleteButton.setTextSize(14);
            deleteButton.setTextColor(Color.rgb(220, 53, 69));

            GradientDrawable deleteBackground = new GradientDrawable();
            deleteBackground.setColor(Color.WHITE);
            deleteBackground.setCornerRadius(dp(10));
            deleteBackground.setStroke(dp(1), Color.rgb(220, 53, 69));

            deleteButton.setBackground(deleteBackground);

            LinearLayout.LayoutParams deleteParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(46)
                    );

            deleteParams.topMargin = dp(8);

            card.addView(deleteButton, deleteParams);

            // Обработчик удаления
            deleteButton.setOnClickListener(v ->
                    showDeleteConfirmation(object)
            );

            objectsContainer.addView(card, cardParams);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    private static class ExpenseObject {

        int id;
        String name;

        boolean isExpanded = false;

        final List<MetadataField> metadata = new ArrayList<>();

        ExpenseObject(int id, String name, List<MetadataField> metadata) {

            this.id = id;
            this.name = name;

            this.metadata.addAll(metadata);
        }
    }


    private static class MetadataField {
        final String key;
        final String value;

        MetadataField(String key, String value) {
            this.key = key;
            this.value = value;
        }
    }

    private static class MetadataInput {
        final EditText key;
        final EditText value;
        final View row;

        MetadataInput(EditText key, EditText value, View row) {
            this.key = key;
            this.value = value;
            this.row = row;
        }
    }

    private void loadObjectsFromDatabase() {

        databaseExecutor.execute(() -> {

            // Получаем все объекты из базы
            List<ExpenseObjectEntity> entities =
                    database.expenseObjectDao().getAll();

            List<ExpenseObject> loadedObjects = new ArrayList<>();

            // Для каждого объекта загружаем его дополнительные поля
            for (ExpenseObjectEntity entity : entities) {

                List<MetadataEntity> metadataEntities =
                        database.metadataDao().getByObjectId(entity.id);

                List<MetadataField> metadata = new ArrayList<>();

                for (MetadataEntity metadataEntity : metadataEntities) {

                    metadata.add(
                            new MetadataField(
                                    metadataEntity.key,
                                    metadataEntity.value
                            )
                    );
                }

                loadedObjects.add(
                        new ExpenseObject(
                                entity.id,
                                entity.name,
                                metadata
                        )
                );
            }

            // Обновляем интерфейс в главном потоке
            runOnUiThread(() -> {

                objects.clear();
                objects.addAll(loadedObjects);

                updateObjectsList();
            });
        });
    }

    // Создание резервной копии
    private void createBackup(Uri uri) {
        databaseExecutor.execute(() -> {
            try {
                BackupManager.createBackup(MainActivity.this, uri);

                runOnUiThread(() ->
                        Toast.makeText(
                                MainActivity.this,
                                "Резервная копия успешно создана",
                                Toast.LENGTH_LONG
                        ).show()
                );

            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(
                                MainActivity.this,
                                "Ошибка создания копии: " + e.getMessage(),
                                Toast.LENGTH_LONG
                        ).show()
                );
            }
        });
    }


    // Подтверждение восстановления
    private void showRestoreConfirmation(Uri uri) {
        new AlertDialog.Builder(this)
                .setTitle("Восстановление данных")
                .setMessage(
                        "Текущие данные приложения будут полностью заменены " +
                                "данными из выбранной резервной копии.\n\n" +
                                "Продолжить?"
                )
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Восстановить", (dialog, which) -> {
                    restoreBackup(uri);
                })
                .show();
    }


    // Восстановление резервной копии
    private void restoreBackup(Uri uri) {
        databaseExecutor.execute(() -> {
            try {
                BackupManager.restoreBackup(MainActivity.this, uri);

                runOnUiThread(() -> {
                    loadObjectsFromDatabase();

                    Toast.makeText(
                            MainActivity.this,
                            "Данные успешно восстановлены",
                            Toast.LENGTH_LONG
                    ).show();
                });

            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(
                                MainActivity.this,
                                "Ошибка восстановления: " + e.getMessage(),
                                Toast.LENGTH_LONG
                        ).show()
                );
            }
        });
    }
}