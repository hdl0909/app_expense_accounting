package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "expense_attachments",
        foreignKeys = @ForeignKey(entity = ExpenseEntity.class,
                parentColumns = "id", childColumns = "expenseId",
                onDelete = ForeignKey.CASCADE),
        indices = {@Index("expenseId")})
public class ExpenseAttachmentEntity {
    @PrimaryKey(autoGenerate = true)
    public int id;
    public int expenseId;
    public String fileName;
    public String mimeType;
    public String relativePath;
    public long fileSize;

    public ExpenseAttachmentEntity(int expenseId, String fileName,
                                   String mimeType, String relativePath, long fileSize) {
        this.expenseId = expenseId;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.relativePath = relativePath;
        this.fileSize = fileSize;
    }
}
