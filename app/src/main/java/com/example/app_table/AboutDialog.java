package com.example.app_table;


import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

public class AboutDialog extends DialogFragment {
    @NonNull @Override
    public Dialog onCreateDialog(Bundle b) {
        return new AlertDialog.Builder(requireContext())
                .setTitle("О приложении")
                .setMessage("Это простое и минималистичное приложение для создания таблиц")
                .setPositiveButton("Понятно", (d, w) -> dismiss())
                .setCancelable(false)
                .create();
    }
}

