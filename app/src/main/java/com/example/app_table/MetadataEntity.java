package com.example.app_table;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "metadata_fields",
        foreignKeys = @ForeignKey(
                entity = ExpenseObjectEntity.class,
                parentColumns = "id",
                childColumns = "objectId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index("objectId")}
)
public class MetadataEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int objectId;

    public String key;

    public String value;

    public MetadataEntity(int objectId, String key, String value) {
        this.objectId = objectId;
        this.key = key;
        this.value = value;
    }
}