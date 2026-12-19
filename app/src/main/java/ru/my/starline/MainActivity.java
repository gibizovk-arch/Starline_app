package ru.my.starline;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int BG = 0xFF07080A, CARD = 0xFF1A1C21, ACTIVE = 0xFF12394D,
            BLUE = 0xFF3BB8F5, GREY = 0xFF8B9098;
    // значок, название, тип команды, значение
    private static final Object[][] EXTRA = {
        {"🧳", "Багажник", "disarm_trunk", 1}, {"📢", "Сигнал", "poke", 1},
        {"🚨", "Тревога", "panic", 1}, {"①", "Аварийка", "flex_1", 1},
        {"②", "Обдув стекла", "flex_2", 1}, {"③", "Flex 3", "flex_3", 1},
    };

    private interface Task { String run() throws Exception; }

    private SharedPreferences prefs;
    private Api api;
    private JSONObject car;           // последнее состояние из StarLine
    private String message = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        api = new Api(prefs);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        draw();
        if (!prefs.getString("cookie", "").isEmpty()) refresh();
    }

    // ---------- экран ----------

    private void draw() {
        LinearLayout root = column();
        root.setPadding(dp(16), dp(24), dp(16), dp(24));

        LinearLayout head = row();
        TextView title = text("Volvo XC60", 28, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, weight());
        head.addView(pill("🔋 " + value("battery", " В"), v -> refresh()));
        head.addView(pill("⟳", v -> refresh()));
        head.addView(pill("⋮", v -> menu()));
        root.addView(head);

        String online = car == null ? "Нет данных" : car.optInt("status") == 1 ? "● В сети" : "○ Не в сети";
        Boolean arm = flag("arm");
        root.addView(text(online + (arm == null ? "" : arm ? " • Под охраной" : " • Охрана снята"), 14, BLUE));

        ImageView photo = new ImageView(this);
        File f = new File(getFilesDir(), "car.img");
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        // стандартная картинка лежит в res/raw/car_default.jpg; если файла нет — показываем заглушку
        int res = getResources().getIdentifier("car_default", "raw", getPackageName());
        if (f.exists() || res != 0) {
            photo.setImageBitmap(f.exists()
                    ? BitmapFactory.decodeFile(f.getPath(), o)
                    : BitmapFactory.decodeStream(getResources().openRawResource(res), null, o));
            photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            photo.setAdjustViewBounds(true);
            root.addView(photo, new LinearLayout.LayoutParams(-1, dp(240)));
        } else {
            root.addView(tile("＋\nДобавить фото машины", false, v -> pickPhoto()),
                    new LinearLayout.LayoutParams(-1, dp(180)));
        }

        String[] keys = {"hood", "door", "trunk"};
        String[] names = {"Капот", "Двери", "Багажник"};
        boolean known = true, closed = true;
        LinearLayout parts = row();
        for (int i = 0; i < keys.length; i++) {
            Boolean open = flag(keys[i]);
            if (open == null) known = false; else if (open) closed = false;
            parts.addView(tile(names[i] + (open == null ? " —" : open ? "\nоткрыт" + (i == 1 ? "ы" : "") : " ✓"),
                    open != null && open, null), weight());
        }
        root.addView(text(!known ? "Состояние дверей неизвестно"
                : closed ? "Двери, капот и багажник закрыты" : "Внимание: что-то открыто", 14, Color.WHITE));
        root.addView(parts);

        Boolean ign = flag("ign");
        boolean running = ign != null && ign;
        LinearLayout main = row();
        main.addView(round("🔒", "Охрана", arm != null && arm, v -> ask("Поставить на охрану", "arm", 1)), weight());
        main.addView(round("🔓", "Снять", false, v -> ask("Снять с охраны", "arm", 0)), weight());
        main.addView(round("⏻", running ? "Заглушить" : "Запуск", running,
                v -> ask(running ? "Заглушить двигатель" : "Запустить двигатель", "ign", running ? 0 : 1)), weight());
        root.addView(main);

        LinearLayout temps = row();
        temps.addView(tile("Двигатель\n" + value("etemp", " °C"), false, null), weight());
        temps.addView(tile("Салон\n" + value("ctemp", " °C"), false, null), weight());
        root.addView(temps);

        JSONObject obd = car == null ? null : car.optJSONObject("obd");
        if (obd != null && obd.has("mileage"))
            root.addView(tile("Пробег по CAN:  " + obd.optString("mileage") + " км", false, null));

        LinearLayout line = null;
        int n = 0;
        for (int i = 0; i < EXTRA.length; i++) {
            if (!shown(i)) continue;
            if (n++ % 3 == 0) { line = row(); root.addView(line); }
            Object[] b = EXTRA[i];
            line.addView(tile(b[0] + "\n" + b[1], false,
                    v -> ask((String) b[1], (String) b[2], (Integer) b[3])), weight());
        }
        if (line != null) while (n++ % 3 != 0) line.addView(new View(this), weight());

        root.addView(text(message, 13, GREY));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(root);
        setContentView(scroll);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, dp(6), 0, dp(6));
        return l;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(dp(4), dp(4), dp(4), dp(4));
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView tile(String s, boolean active, View.OnClickListener click) {
        TextView t = text(s, 15, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(16), dp(8), dp(16));
        t.setBackground(shape(active ? ACTIVE : CARD, 18));
        t.setOnClickListener(click);
        return t;
    }

    private TextView pill(String s, View.OnClickListener click) {
        TextView t = tile(s, false, click);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(dp(6), 0, 0, 0);
        t.setLayoutParams(p);
        return t;
    }

    private View round(String icon, String label, boolean active, View.OnClickListener click) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView circle = text(icon, 26, active ? BLUE : Color.WHITE);
        circle.setGravity(Gravity.CENTER);
        circle.setBackground(shape(active ? ACTIVE : CARD, 40));
        circle.setOnClickListener(click);
        box.addView(circle, new LinearLayout.LayoutParams(dp(76), dp(76)));
        box.addView(text(label, 13, active ? Color.WHITE : GREY));
        return box;
    }

    // ---------- данные ----------

    private String value(String key, String unit) {
        return car == null || !car.has(key) || car.isNull(key) ? "—" : car.optString(key) + unit;
    }

    /** true/false или null, если блок не сообщает это состояние. */
    private Boolean flag(String key) {
        JSONObject s = car == null ? null : car.optJSONObject("car_state");
        Object v = s == null ? null : s.opt(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) {
            int n = ((Number) v).intValue();
            if (n == 0 || n == 1) return n == 1;
        }
        return null;
    }

    /** Первое устройство аккаунта. */
    private JSONObject fetchCar() throws Exception {
        JSONObject info = new JSONObject(api.userInfo());
        JSONArray list = info.optJSONArray("devices");
        if (list == null || list.length() == 0) list = info.optJSONArray("shared_devices");
        if (list == null || list.length() == 0) throw new Exception("Устройства не найдены: " + info);
        return list.getJSONObject(0);
    }

    private void refresh() {
        run(() -> { car = fetchCar(); return ""; });
    }

    private void ask(String name, String type, int value) {
        new AlertDialog.Builder(this).setMessage(name + "?")
                .setPositiveButton("Да", (d, w) -> run(() -> {
                    String r = api.command(fetchCar().getString("device_id"), type, value);
                    Thread.sleep(3000);
                    car = fetchCar();
                    return "Ответ на команду: " + r;
                }))
                .setNegativeButton("Нет", null).show();
    }

    private void run(Task task) {
        message = "Подождите…";
        draw();
        new Thread(() -> {
            String result;
            try {
                result = task.run();
            } catch (Exception e) {
                result = "Ошибка: " + e.getMessage();
            }
            String text = result;
            runOnUiThread(() -> { message = text; draw(); });
        }).start();
    }

    // ---------- меню ----------

    private void menu() {
        String[] items = {"Настройки и вход", "Выбрать кнопки", "Фото машины",
                "Список команд блока", "Все данные о машине"};
        new AlertDialog.Builder(this).setItems(items, (d, i) -> {
            if (i == 0) settings();
            else if (i == 1) choose();
            else if (i == 2) pickPhoto();
            else if (i == 3) run(() -> { show(api.controls(fetchCar().getString("device_id"))); return ""; });
            else run(() -> { show(api.userInfo()); return ""; });
        }).show();
    }

    private void show(String json) {
        String pretty;
        try { pretty = new JSONObject(json).toString(2); } catch (JSONException e) { pretty = json; }
        String s = pretty;
        runOnUiThread(() -> {
            TextView t = new TextView(this);
            t.setText(s);
            t.setTextIsSelectable(true);
            ScrollView sc = new ScrollView(this);
            sc.addView(t);
            new AlertDialog.Builder(this).setView(sc).setPositiveButton("Закрыть", null).show();
        });
    }

    private boolean shown(int i) { return prefs.getBoolean("x" + i, i < 2); }

    private void choose() {
        CharSequence[] names = new CharSequence[EXTRA.length];
        boolean[] on = new boolean[EXTRA.length];
        for (int i = 0; i < EXTRA.length; i++) {
            names[i] = (String) EXTRA[i][1];
            on[i] = shown(i);
        }
        new AlertDialog.Builder(this)
                .setMultiChoiceItems(names, on, (d, i, v) -> prefs.edit().putBoolean("x" + i, v).apply())
                .setPositiveButton("Готово", null)
                .setOnDismissListener(d -> draw()).show();
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 1 || result != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData());
             OutputStream out = new FileOutputStream(new File(getFilesDir(), "car.img"))) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        } catch (Exception e) {
            message = "Не удалось открыть фото: " + e.getMessage();
        }
        draw();
    }

    private void settings() {
        LinearLayout form = column();
        String[] keys = {"appId", "secret", "login", "password"};
        String[] hints = {"AppId", "Secret", "Логин StarLine", "Пароль StarLine", "Код из SMS (если попросят)"};
        EditText[] f = new EditText[5];
        for (int i = 0; i < 5; i++) {
            f[i] = new EditText(this);
            f[i].setHint(hints[i]);
            if (i == 1 || i == 3)
                f[i].setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            if (i < 4) f[i].setText(prefs.getString(keys[i], ""));
            form.addView(f[i]);
        }
        new AlertDialog.Builder(this).setView(form).setPositiveButton("Войти", (d, w) -> {
            SharedPreferences.Editor e = prefs.edit();
            for (int i = 0; i < 4; i++) e.putString(keys[i], f[i].getText().toString().trim());
            e.apply();
            String sms = f[4].getText().toString().trim();
            run(() -> { api.login(sms); car = fetchCar(); return "Вход выполнен"; });
        }).setNegativeButton("Отмена", null).show();
    }
}
