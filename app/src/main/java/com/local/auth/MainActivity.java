package com.local.auth;

import android.app.*;
import android.content.*;
import android.content.ClipboardManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.io.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int EXPORT = 1, IMPORT = 2;
    private JSONArray accounts = new JSONArray();
    private final List<JSONObject> shown = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean ready;
    private String query = "";
    private BaseAdapter adapter;
    private final Runnable tick = new Runnable() {
        public void run() {
            adapter.notifyDataSetChanged();
            handler.postDelayed(this, 1000 - System.currentTimeMillis() % 1000);
        }
    };

    @Override protected void attachBaseContext(Context base) {
        SharedPreferences p = base.getSharedPreferences("ui", 0);
        if (p.contains("dark")) {
            Configuration c = new Configuration(base.getResources().getConfiguration());
            c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | (p.getBoolean("dark", false) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout bar = new LinearLayout(this);
        button(bar, "＋ إضافة", v -> addMenu());
        button(bar, "نسخ احتياطي", v -> backupMenu());
        button(bar, "◐ المظهر", v -> {
            boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            getSharedPreferences("ui", 0).edit().putBoolean("dark", !dark).apply();
            recreate();
        });
        root.addView(bar);
        EditText search = field(root, "🔍 بحث");
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { query = s.toString(); filter(); }
        });
        ListView list = new ListView(this);
        TextView empty = text("لا توجد حسابات", 18);
        empty.setGravity(Gravity.CENTER);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) { return row(shown.get(i), old); }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> copy(shown.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> { delete(shown.get(i)); return true; });
        setContentView(root);
        try { accounts = Vault.load(this); ready = true; }
        catch (Exception e) { toast("تعذر فتح الخزنة؛ لن يتم تغيير بياناتها"); }
        filter();
        handleLink(getIntent());
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleLink(i); }

    private void handleLink(Intent i) {
        String link = i.getDataString();
        if (link == null) return;
        setIntent(new Intent());
        try {
            JSONObject a = Otp.parse(link);
            show(new AlertDialog.Builder(this).setTitle("إضافة حساب؟")
                    .setMessage(a.getString("name") + "\n" + a.getString("user"))
                    .setPositiveButton("إضافة", (d, w) -> merge(new JSONArray().put(a)))
                    .setNegativeButton("إلغاء", null).create());
        } catch (Exception e) { toast(e.getMessage()); }
    }

    private View row(JSONObject a, View old) {
        LinearLayout box = (LinearLayout) old;
        if (box == null) {
            box = column();
            box.addView(text("", 15));
            TextView code = text("", 36);
            code.setTextDirection(View.TEXT_DIRECTION_LTR);
            box.addView(code);
            box.addView(new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal), -1, -2);
        }
        try {
            long now = System.currentTimeMillis() / 1000;
            int period = a.getInt("period"), left = period - (int) (now % period);
            String code = Otp.code(a, now);
            ((TextView) box.getChildAt(0)).setText(a.getString("name") + "  " + a.getString("user") + "  •  " + left + "ث");
            ((TextView) box.getChildAt(1)).setText(code.substring(0, code.length() / 2) + " " + code.substring(code.length() / 2));
            ProgressBar bar = (ProgressBar) box.getChildAt(2);
            bar.setMax(period);
            bar.setProgress(left);
        } catch (Exception e) { ((TextView) box.getChildAt(1)).setText("خطأ"); }
        return box;
    }

    private void filter() {
        shown.clear();
        String q = query.toLowerCase();
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject a = accounts.optJSONObject(i);
            if ((a.optString("name") + " " + a.optString("user")).toLowerCase().contains(q)) shown.add(a);
        }
        adapter.notifyDataSetChanged();
    }

    private boolean commit(JSONArray next) {
        if (!ready) { toast("الخزنة غير متاحة"); return false; }
        try { Vault.save(this, next); }
        catch (Exception e) { toast("تعذر الحفظ"); return false; }
        accounts = next;
        filter();
        return true;
    }

    private void merge(JSONArray in) {
        try {
            JSONArray next = new JSONArray(accounts.toString());
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < next.length(); i++) seen.add(id(next.getJSONObject(i)));
            int added = 0;
            for (int i = 0; i < in.length(); i++) {
                JSONObject o = in.getJSONObject(i);
                JSONObject a = Otp.account(o.getString("name"), o.getString("user"), o.getString("secret"),
                        o.getInt("digits"), o.getInt("period"), o.getString("algo"));
                if (seen.add(id(a))) { next.put(a); added++; }
            }
            if (commit(next)) toast("أضيف: " + added);
        } catch (Exception e) { toast("بيانات غير صالحة"); }
    }

    private String id(JSONObject a) { return a.optString("name") + "|" + a.optString("user") + "|" + a.optString("secret"); }

    private void copy(JSONObject a) {
        try {
            ClipData clip = ClipData.newPlainText("OTP", Otp.code(a, System.currentTimeMillis() / 1000));
            PersistableBundle extra = new PersistableBundle();
            extra.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extra);
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);
            toast("تم نسخ الكود");
        } catch (Exception e) { toast("تعذر النسخ"); }
    }

    private void delete(JSONObject a) {
        show(new AlertDialog.Builder(this).setTitle("حذف " + a.optString("name") + "؟")
                .setMessage("عطّل التحقق بخطوتين في الخدمة أولًا، وإلا قد تفقد الدخول إلى حسابك.")
                .setPositiveButton("حذف", (d, w) -> {
                    JSONArray next = new JSONArray();
                    for (int i = 0; i < accounts.length(); i++)
                        if (accounts.optJSONObject(i) != a) next.put(accounts.optJSONObject(i));
                    commit(next);
                }).setNegativeButton("إلغاء", null).create());
    }

    private void addMenu() {
        show(new AlertDialog.Builder(this).setItems(new String[]{"مسح QR", "إدخال يدوي", "لصق رابط otpauth"}, (d, w) -> {
            if (w == 0) new IntentIntegrator(this).setDesiredBarcodeFormats("QR_CODE")
                    .setBeepEnabled(false).setOrientationLocked(false).setPrompt("وجّه الكاميرا نحو الرمز").initiateScan();
            else if (w == 1) manual();
            else {
                LinearLayout box = column();
                EditText link = field(box, "otpauth://totp/...");
                form("لصق الرابط", box, () -> merge(new JSONArray().put(Otp.parse(link.getText().toString()))));
            }
        }).create());
    }

    private void manual() {
        LinearLayout box = column();
        EditText name = field(box, "اسم الخدمة"), user = field(box, "البريد / المستخدم"), secret = field(box, "المفتاح السري Base32");
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        form("حساب جديد", box, () -> {
            if (name.getText().toString().trim().isEmpty()) throw new IllegalArgumentException("اكتب اسم الخدمة");
            merge(new JSONArray().put(Otp.account(name.getText().toString().trim(), user.getText().toString().trim(),
                    secret.getText().toString(), 6, 30, "SHA1")));
        });
    }

    private void backupMenu() {
        show(new AlertDialog.Builder(this).setItems(new String[]{"تصدير", "استيراد"}, (d, w) -> {
            Intent i = new Intent(w == 0 ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(w == 0 ? "application/json" : "*/*");
            if (w == 0) i.putExtra(Intent.EXTRA_TITLE, "authenticator-backup.json");
            startActivityForResult(i, w == 0 ? EXPORT : IMPORT);
        }).create());
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        IntentResult scan = IntentIntegrator.parseActivityResult(request, result, data);
        if (scan != null) {
            if (scan.getContents() != null) {
                try { merge(new JSONArray().put(Otp.parse(scan.getContents()))); }
                catch (Exception e) { toast(e.getMessage()); }
            }
        } else if (result == RESULT_OK && data != null) askPassword(request, data.getData());
    }

    private void askPassword(int request, Uri uri) {
        LinearLayout box = column();
        int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        EditText pass = field(box, "كلمة المرور"), again = request == EXPORT ? field(box, "تأكيد كلمة المرور") : null;
        pass.setInputType(type);
        if (again != null) again.setInputType(type);
        form("كلمة مرور النسخة", box, () -> {
            char[] p = pass.getText().toString().toCharArray();
            if (again != null && (p.length < 8 || !pass.getText().toString().equals(again.getText().toString())))
                throw new IllegalArgumentException("8 أحرف على الأقل ومتطابقتان");
            if (request == EXPORT && !ready) throw new IllegalStateException("الخزنة غير متاحة");
            String plain = accounts.toString();
            toast("جارٍ التنفيذ…");
            new Thread(() -> {
                try {
                    if (request == EXPORT) {
                        byte[] out = Vault.export(p, plain).getBytes("UTF-8");
                        try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) { os.write(out); }
                        handler.post(() -> toast("تم التصدير"));
                    } else {
                        ByteArrayOutputStream buf = new ByteArrayOutputStream();
                        try (InputStream is = getContentResolver().openInputStream(uri)) {
                            byte[] b = new byte[4096];
                            for (int n; (n = is.read(b)) > 0; ) {
                                buf.write(b, 0, n);
                                if (buf.size() > 2_000_000) throw new IOException("large");
                            }
                        }
                        JSONArray in = Vault.restore(p, buf.toString("UTF-8"));
                        handler.post(() -> merge(in));
                    }
                } catch (Exception e) { handler.post(() -> toast("فشلت العملية: تأكد من الملف وكلمة المرور")); }
            }).start();
        });
    }

    private interface Action { void run() throws Exception; }

    private void form(String title, View body, Action ok) {
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(body)
                .setPositiveButton("موافق", null).setNegativeButton("إلغاء", null).create();
        show(d);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try { ok.run(); d.dismiss(); } catch (Exception e) { toast(e.getMessage()); }
        });
    }

    private void show(AlertDialog d) {
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (12 * getResources().getDisplayMetrics().density);
        l.setPadding(p, p, p, p);
        return l;
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        return t;
    }

    private EditText field(LinearLayout parent, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        parent.addView(e, -1, -2);
        return e;
    }

    private void button(LinearLayout bar, String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(click);
        bar.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
