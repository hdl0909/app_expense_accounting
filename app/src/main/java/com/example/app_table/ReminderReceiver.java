package com.example.app_table;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;

public class ReminderReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "expense_reminders_channel";
    private static final String PREFS = "expense_reminders";
    private static final String KEY = "items";

    @Override
    public void onReceive(Context context, Intent intent) {
        int id = intent.getIntExtra("reminder_id", 0);
        String message = intent.getStringExtra("reminder_message");
        if (message == null || message.trim().isEmpty()) message = "Напоминание";
        createChannel(context);

        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(context.getApplicationInfo().icon)
                    // Пользовательский текст является главным сообщением уведомления.
                    .setContentTitle(message)
                    .setContentText("")
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true);
            NotificationManagerCompat.from(context).notify(id, notification.build());
        }
        scheduleNextOccurrence(context, id);
    }

    private void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "Напоминания", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Пользовательские напоминания");
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void scheduleNextOccurrence(Context context, int id) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONArray old;
        try { old = new JSONArray(prefs.getString(KEY, "[]")); }
        catch (JSONException e) { return; }
        JSONArray updated = new JSONArray();
        boolean found = false;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null) continue;
            if (item.optInt("id", -1) != id) { updated.put(item); continue; }
            found = true;
            int repeatDays = item.optInt("repeatDays", 0);
            if (repeatDays > 0) {
                long nextTime = item.optLong("time", System.currentTimeMillis());
                Calendar next = Calendar.getInstance();
                next.setTimeInMillis(nextTime);
                do { next.add(Calendar.DAY_OF_YEAR, repeatDays); }
                while (next.getTimeInMillis() <= System.currentTimeMillis());
                try {
                    item.put("time", next.getTimeInMillis());
                    updated.put(item);
                    ExpensesActivity.scheduleReminder(context, id, next.getTimeInMillis(),
                            item.optString("message", "Напоминание"));
                } catch (JSONException ignored) { }
            }
            // Однократное напоминание не добавляется обратно в список.
        }
        if (found) prefs.edit().putString(KEY, updated.toString()).apply();
    }

    static void removeReminder(Context context, int id) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONArray old;
        try { old = new JSONArray(prefs.getString(KEY, "[]")); }
        catch (JSONException e) { old = new JSONArray(); }
        JSONArray updated = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && item.optInt("id", -1) != id) updated.put(item);
        }
        prefs.edit().putString(KEY, updated.toString()).apply();
    }
}
