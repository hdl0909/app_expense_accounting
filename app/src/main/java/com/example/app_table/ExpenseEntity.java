package com.example.app_table;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "expenses",
        foreignKeys = @ForeignKey(
                entity = ExpenseCategoryEntity.class,
                parentColumns = "id",
                childColumns = "categoryId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index("categoryId"), @Index("parentExpenseId"), @Index("templateId")}
)
public class ExpenseEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int categoryId;

    /** ID родительского экземпляра; NULL у корневой карточки. */
    public Integer parentExpenseId;

    /** Шаблон определяет общий набор полей карточек одного уровня. */
    @ColumnInfo(defaultValue = "0")
    public int templateId;
    public long amount;
    public long date;
    public String description;

    // Название карточки, признак незавершённого черновика и ручной порядок.
    public String title;
    public boolean isDraft;
    public int sortOrder;

    public ExpenseEntity(int categoryId, long amount, long date, String description) {
        this.categoryId = categoryId;
        this.parentExpenseId = null;
        this.templateId = 0;
        this.amount = amount;
        this.date = date;
        this.description = description;
        this.title = null;
        this.isDraft = false;
        this.sortOrder = 0;
    }
}
