package app.nutrilog;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class Journal extends SQLiteOpenHelper {
    private static final String ENTRY_COLUMNS = "id, name, kcal, protein, fat, carbs, estimated, food_id, serving,"
            + " energy_unit, label_kcal, label_protein, label_fat, label_carbs, label_units, label_basis_grams";
    private static final String[] LABEL_MACROS = {"label_protein", "label_fat", "label_carbs"};
    private static final Pattern SPACES = Pattern.compile("\\s+");

    static final class Packaging {
        final Nutrition.QuickAmount label;
        final double grams;
        final double basisGrams;

        Packaging(Nutrition.QuickAmount label, double grams) {
            this(label, grams, Nutrition.DEFAULT_LABEL_GRAMS);
        }

        Packaging(Nutrition.QuickAmount label, double grams, double basisGrams) {
            this.label = label;
            this.grams = grams;
            this.basisGrams = basisGrams;
        }
    }

    static final class DailyIntake {
        final LocalDate day;
        final Nutrition.Amount amount;

        DailyIntake(LocalDate day, Nutrition.Amount amount) {
            this.day = day;
            this.amount = amount;
        }
    }

    static final class Entry {
        final long id;
        final String name;
        final Nutrition.Amount amount;
        final int estimated;
        final String foodId;
        final double serving;
        final int energyUnit;
        final Packaging packaging;
        final String historyName;

        Entry(long id, String name, Nutrition.Amount amount,
              int estimated, String foodId, double serving, int energyUnit, Packaging packaging) {
            this.id = id;
            this.name = name;
            this.amount = amount;
            this.estimated = estimated;
            this.foodId = foodId;
            this.serving = serving;
            this.energyUnit = energyUnit;
            this.packaging = packaging;
            this.historyName = foodId == null ? historyKey(name) : null;
        }
    }

    Journal(Context context) {
        super(context, "journal.db", null, 5);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY, day TEXT NOT NULL,"
                + " name TEXT NOT NULL, kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL,"
                + " carbs REAL NOT NULL, estimated INTEGER NOT NULL, food_id TEXT, serving REAL NOT NULL)");
        db.execSQL("CREATE INDEX entries_day ON entries(day, id)");
        addHistoryColumns(db);
        createHiddenFoodHistory(db);
        addLabelBasisColumn(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 3 || oldVersion == 4) {
            if (oldVersion == 3) createHiddenFoodHistory(db);
            addLabelBasisColumn(db);
            return;
        } else if (oldVersion == 1) {
            db.execSQL("ALTER TABLE entries RENAME TO entries_v1");
            db.execSQL("DROP INDEX IF EXISTS entries_day");
            onCreate(db);
            db.execSQL("INSERT INTO entries (id, day, name, kcal, protein, fat, carbs, estimated, food_id, serving)"
                    + " SELECT id, day, name, kcal, protein, fat, carbs, estimated, food_id, serving FROM entries_v1");
            db.execSQL("DROP TABLE entries_v1");
        } else if (oldVersion == 2) {
            addHistoryColumns(db);
            createHiddenFoodHistory(db);
            addLabelBasisColumn(db);
        } else {
            throw new IllegalStateException("Unsupported journal upgrade");
        }
        try (Cursor rows = db.rawQuery("SELECT id, name FROM entries WHERE food_id IS NULL ORDER BY id", null)) {
            ContentValues values = new ContentValues(1);
            while (rows.moveToNext()) {
                String key = historyKey(rows.getString(1));
                if (key == null) continue;
                values.put("history_name", key);
                db.update("entries", values, "id = ?", new String[]{rows.getString(0)});
            }
        }
    }

    private static void createHiddenFoodHistory(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE hidden_food_history (food_id TEXT NOT NULL PRIMARY KEY)");
    }

    private static void addLabelBasisColumn(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE entries ADD COLUMN label_basis_grams REAL NOT NULL DEFAULT 100"
                + " CHECK (label_basis_grams > 0)");
    }

    private static void addHistoryColumns(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE entries ADD COLUMN history_name TEXT");
        db.execSQL("ALTER TABLE entries ADD COLUMN energy_unit INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE entries ADD COLUMN label_kcal REAL");
        for (String column : LABEL_MACROS) db.execSQL("ALTER TABLE entries ADD COLUMN " + column + " REAL");
        db.execSQL("ALTER TABLE entries ADD COLUMN label_units REAL");
        db.execSQL("CREATE INDEX entries_history ON entries(history_name, id) WHERE history_name IS NOT NULL");
    }

    List<Entry> entries(LocalDate day) {
        return readEntries("SELECT " + ENTRY_COLUMNS + " FROM entries WHERE day = ? ORDER BY id",
                new String[]{day.toString()});
    }

    List<DailyIntake> dailyIntake(LocalDate through) {
        ArrayList<DailyIntake> result = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT day, SUM(kcal), SUM(protein), SUM(fat), SUM(carbs)"
                        + " FROM entries WHERE day <= ? GROUP BY day ORDER BY day DESC", new String[]{through.toString()})) {
            while (rows.moveToNext()) {
                result.add(new DailyIntake(LocalDate.parse(rows.getString(0)), new Nutrition.Amount(
                        rows.getDouble(1), rows.getDouble(2), rows.getDouble(3), rows.getDouble(4))));
            }
        }
        return result;
    }

    List<Entry> history() {
        return readEntries("SELECT " + ENTRY_COLUMNS + " FROM entries WHERE id IN ("
                + "SELECT MAX(id) FROM entries WHERE history_name IS NOT NULL AND food_id IS NULL GROUP BY history_name)"
                + " ORDER BY id DESC", null);
    }

    List<Entry> recordedFoods() {
        return readEntries("SELECT " + ENTRY_COLUMNS + " FROM entries WHERE id IN ("
                + "SELECT MAX(id) FROM entries WHERE food_id IS NOT NULL GROUP BY food_id"
                + " UNION ALL SELECT MAX(id) FROM entries WHERE food_id IS NULL AND history_name IS NOT NULL"
                + " GROUP BY history_name, (label_kcal IS NOT NULL)) ORDER BY id DESC", null);
    }

    List<String> addedFoodIds() {
        ArrayList<String> ids = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT food_id FROM entries WHERE food_id IS NOT NULL"
                        + " AND food_id NOT IN (SELECT food_id FROM hidden_food_history)"
                        + " GROUP BY food_id ORDER BY MAX(id) DESC", null)) {
            while (rows.moveToNext()) ids.add(rows.getString(0));
        }
        return ids;
    }

    void hideAddedFood(String foodId) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO hidden_food_history (food_id) VALUES (?)",
                new String[]{foodId});
    }

    private List<Entry> readEntries(String query, String[] arguments) {
        ArrayList<Entry> result = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(query, arguments)) {
            while (rows.moveToNext()) {
                Packaging packaging = null;
                if (!rows.isNull(10)) {
                    Double[] macros = new Double[LABEL_MACROS.length];
                    for (int i = 0; i < macros.length; i++) {
                        if (!rows.isNull(11 + i)) macros[i] = rows.getDouble(11 + i);
                    }
                    packaging = new Packaging(new Nutrition.QuickAmount(rows.getDouble(10), macros),
                            rows.getDouble(14), rows.getDouble(15));
                }
                result.add(new Entry(rows.getLong(0), rows.getString(1), new Nutrition.Amount(
                        rows.getDouble(2), rows.getDouble(3), rows.getDouble(4), rows.getDouble(5)),
                        rows.getInt(6), rows.getString(7), rows.getDouble(8), rows.getInt(9), packaging));
            }
        }
        return result;
    }

    static List<Entry> matchHistory(List<Entry> history, String input, int limit) {
        String query = normalizeName(input);
        ArrayList<Entry> exact = new ArrayList<>();
        ArrayList<Entry> prefix = new ArrayList<>();
        ArrayList<Entry> contains = new ArrayList<>();
        ArrayList<Entry> partial = new ArrayList<>();
        for (Entry entry : history) {
            String name = entry.historyName;
            if (name == null) continue;
            if (name.equals(query)) exact.add(entry);
            else if (name.startsWith(query)) prefix.add(entry);
            else if (name.contains(query)) contains.add(entry);
            else if (FoodCatalog.containsInOrder(name, query)) partial.add(entry);
        }
        exact.addAll(prefix);
        exact.addAll(contains);
        exact.addAll(partial);
        return exact.subList(0, Math.min(limit, exact.size()));
    }

    private static String historyKey(String name) {
        String key = normalizeName(name);
        return key.isEmpty() || key.equals("快速记录") ? null : key;
    }

    private static String normalizeName(String name) {
        return SPACES.matcher(Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT))
                .replaceAll("");
    }

    void save(LocalDate day, Entry entry) {
        ContentValues values = new ContentValues();
        values.put("day", day.toString());
        values.put("name", entry.name);
        values.put("kcal", entry.amount.kcal);
        values.put("protein", entry.amount.grams[0]);
        values.put("fat", entry.amount.grams[1]);
        values.put("carbs", entry.amount.grams[2]);
        values.put("estimated", entry.estimated);
        values.put("food_id", entry.foodId);
        values.put("serving", entry.serving);
        values.put("history_name", entry.historyName);
        values.put("energy_unit", entry.energyUnit);
        Packaging packaging = entry.packaging;
        values.put("label_kcal", packaging == null ? null : packaging.label.kcal);
        for (int i = 0; i < LABEL_MACROS.length; i++) {
            values.put(LABEL_MACROS[i], packaging == null ? null : packaging.label.grams[i]);
        }
        values.put("label_units", packaging == null ? null : packaging.grams);
        values.put("label_basis_grams", packaging == null ? Nutrition.DEFAULT_LABEL_GRAMS : packaging.basisGrams);
        SQLiteDatabase db = getWritableDatabase();
        if (entry.id != 0) {
            if (db.update("entries", values, "id = ?", new String[]{Long.toString(entry.id)}) != 1) {
                throw new IllegalStateException("Entry no longer exists");
            }
            return;
        }
        db.beginTransaction();
        try {
            db.insertOrThrow("entries", null, values);
            if (entry.foodId != null) {
                db.delete("hidden_food_history", "food_id = ?", new String[]{entry.foodId});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void delete(long id) {
        getWritableDatabase().delete("entries", "id = ?", new String[]{Long.toString(id)});
    }
}
