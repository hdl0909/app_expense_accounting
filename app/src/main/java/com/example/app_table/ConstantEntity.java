package com.example.app_table;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "app_constants",
        indices = {
                @Index(value = {"name"}, unique = true)
        }
)
public class ConstantEntity {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String name;
    public String value;
    public String unit;

    public ConstantEntity(String name, String value, String unit) {
        this.name = name;
        this.value = value;
        this.unit = unit;
    }
}