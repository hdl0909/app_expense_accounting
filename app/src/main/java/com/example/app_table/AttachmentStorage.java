package com.example.app_table;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

public final class AttachmentStorage {
    private AttachmentStorage() {}

    public static File directory(Context context) {
        File dir = new File(context.getFilesDir(), "expense_attachments");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("Не удалось создать папку вложений.");
        }
        return dir;
    }

    public static File copyFromUri(Context context, Uri uri, String extension) throws Exception {
        String safeExtension = extension == null ? "" : extension.replaceAll("[^A-Za-z0-9.]", "");
        File target = new File(directory(context), UUID.randomUUID().toString() + safeExtension);
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) throw new Exception("Не удалось прочитать выбранный файл.");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
        return target;
    }

    public static void delete(Context context, String relativePath) {
        if (relativePath == null) return;
        File file = new File(context.getFilesDir(), relativePath);
        if (file.exists()) file.delete();
    }

    public static File resolve(Context context, String relativePath) {
        return new File(context.getFilesDir(), relativePath);
    }
}
