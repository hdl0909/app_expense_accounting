package com.example.app_table;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;

public class ReminderBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("expense_reminders", Context.MODE_PRIVATE);
        JSONArray reminders;
        try { reminders = new JSONArray(prefs.getString("items", "[]")); }
        catch (JSONException e) { return; }
        long now = System.currentTimeMillis();
        JSONArray updated = new JSONArray();
        for (int i = 0; i < reminders.length(); i++) {
            JSONObject item = reminders.optJSONObject(i);
            if (item == null) continue;
            int id = item.optInt("id", 0);
            long time = item.optLong("time", 0);
            int repeatDays = item.optInt("repeatDays", 0);
            if (id == 0) continue;
            if (repeatDays > 0 && time <= now) {
                Calendar next = Calendar.getInstance();
                next.setTimeInMillis(time > 0 ? time : now);
                do { next.add(Calendar.DAY_OF_YEAR, repeatDays); }
                while (next.getTimeInMillis() <= now);
                time = next.getTimeInMillis();
                try { item.put("time", time); } catch (JSONException ignored) { }
            }
            if (time > now) {
                updated.put(item);
                ExpensesActivity.scheduleReminder(context, id, time,
                        item.optString("message", "Напоминание"));
            }
        }
        prefs.edit().putString("items", updated.toString()).apply();
    }
}
