package app.nutrilog;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import static app.nutrilog.Design.*;

public final class MainActivity extends Activity {
    private static final int DIARY = 0;
    private static final int ADD = 1;
    private static final int STATS = 2;
    private static final int RECOMMEND = 3;
    private static final int FOOD_PAGE_SIZE = 8;
    private static final int NUMBER = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
    private static final int TEXT = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    private static final int ENERGY_LENGTH = 14;
    private static final int PORTION_LENGTH = 13;
    private static final int MACRO_LENGTH = 12;
    private static final MathContext DISPLAY_PRECISION = new MathContext(15);
    private static final String[] TAB_NAMES = {"日记", "记录", "统计"};
    private static final String[] TAB_ICONS = {"journal", "add", "goal"};
    private static final String[] SEX = {"请选择", "女性", "男性"};
    private static final String[] ACTIVITY = {"久坐，较少运动", "轻度活动", "中等活动", "高强度活动"};
    private static final String[] ENERGY_UNITS = {"千焦", "千卡"};
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("uuuu年M月d日 · EEEE", Locale.SIMPLIFIED_CHINESE);
    private static final Nutrition.Amount ZERO = new Nutrition.Amount(0, 0, 0, 0);

    private Design ui;
    private Journal journal;
    private FoodCatalog catalog;
    private SharedPreferences profile;
    private Nutrition.Goal goal;
    private LocalDate day;
    private LocalDate lastToday;
    private LinearLayout root;
    private LinearLayout body;
    private final ArrayDeque<LinearLayout> detailPages = new ArrayDeque<>();
    private Journal.Entry editing;
    private int tab;
    private int recommendedNutrient;
    private boolean recommendByCalories;
    private boolean goalSettingsOpen;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Design(this);
        journal = new Journal(this);
        profile = getSharedPreferences("profile", MODE_PRIVATE);
        try {
            catalog = new FoodCatalog(this);
        } catch (IOException error) {
            TextView message = ui.text("食物库读取失败。请重新安装食刻。", 18, ERROR, true);
            ui.allPadding(message, 24);
            setContentView(message);
            return;
        }
        lastToday = LocalDate.now();
        day = state == null ? lastToday : LocalDate.parse(state.getString("day", lastToday.toString()));
        tab = state == null ? DIARY : state.getInt("tab", DIARY);
        boolean restoreRecord = state != null && (tab == ADD || state.getBoolean("recordOpen"));
        if (tab == ADD) tab = DIARY;
        if (state != null) {
            recommendedNutrient = state.getInt("recommendedNutrient");
            recommendByCalories = state.getBoolean("recommendByCalories");
        }
        if (restoreRecord) {
            long entryId = state.getLong("editing");
            for (Journal.Entry entry : journal.entries(day)) if (entry.id == entryId) editing = entry;
        }
        goal = restoreGoal();
        render();
        if (state != null && state.getBoolean("goalSettingsOpen")) {
            openGoalSettings();
        } else if (restoreRecord) {
            if (editing == null) navigate(ADD);
            else editRecord(editing);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        LocalDate now = LocalDate.now();
        if (day != null && !now.equals(lastToday)) {
            if (lastToday.equals(day) && tab == DIARY && detailPages.isEmpty()) day = now;
            lastToday = now;
            if ((tab == DIARY || tab == STATS) && detailPages.isEmpty()) render();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (day == null) return;
        state.putString("day", day.toString());
        state.putInt("tab", tab);
        state.putBoolean("recordOpen", !detailPages.isEmpty() && !goalSettingsOpen && tab != RECOMMEND);
        state.putBoolean("goalSettingsOpen", goalSettingsOpen);
        state.putBoolean("recommendByCalories", recommendByCalories);
        if (tab == RECOMMEND) state.putInt("recommendedNutrient", recommendedNutrient);
        if (editing != null) state.putLong("editing", editing.id);
    }

    @Override protected void onDestroy() {
        if (journal != null) journal.close();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!detailPages.isEmpty()) closeDetailPage();
        else if (tab != DIARY && catalog != null) navigate(DIARY);
        else super.onBackPressed();
    }

    private void navigate(int destination) {
        hideKeyboard();
        editing = null;
        if (destination == ADD) {
            openRecordPage("记录饮食", recordForm());
            return;
        }
        detailPages.clear();
        goalSettingsOpen = false;
        tab = destination;
        render();
    }

    private void openRecordPage(String heading, View form) {
        openDetailPage(heading, day.format(DAY_LABEL), form);
    }

    private void openDetailPage(String heading, String subheading, View form) {
        LinearLayout page = ui.column();
        page.setBackgroundColor(PAPER);
        page.setFocusableInTouchMode(true);
        LinearLayout content = ui.column();
        content.setPadding(ui.dp(19), ui.dp(11), ui.dp(19), ui.dp(22));
        LinearLayout header = ui.row();
        header.addView(ui.button("返回", false, v -> closeDetailPage()));
        ui.space(header, 12);
        ui.weight(header, ui.text(heading, 23, INK, true));
        content.addView(header);
        ui.gap(content, 7);
        content.addView(ui.text(subheading, 14, MUTED, false));
        ui.gap(content, 14);
        content.addView(form);
        page.addView(scrollContent(content), new LinearLayout.LayoutParams(-1, 0, 1));
        detailPages.push(page);
        setContentView(page);
        page.requestFocus();
    }

    private void closeDetailPage() {
        hideKeyboard();
        detailPages.pop();
        LinearLayout previous = detailPages.peek();
        if (previous == null) {
            editing = null;
            goalSettingsOpen = false;
            previous = root;
        }
        setContentView(previous);
        previous.requestFocus();
    }

    private void focusPage() {
        LinearLayout page = detailPages.peek();
        (page == null ? root : page).requestFocus();
    }

    private void render() {
        root = ui.column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        setContentView(root);

        body = ui.column();
        body.setPadding(ui.dp(19), ui.dp(11), ui.dp(19), ui.dp(22));
        root.addView(scrollContent(body), new LinearLayout.LayoutParams(-1, 0, 1));
        if (tab != DIARY) brand();
        if (tab == DIARY) diary();
        else if (tab == RECOMMEND) recommendedFoods();
        else statistics();
        navigationBar();
        root.requestFocus();
    }

    private ScrollView scrollContent(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout container = new FrameLayout(this);
        container.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        scroll.addView(container, new ScrollView.LayoutParams(-1, -2));
        container.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = Math.min(right - left, ui.dp(600));
            if (width > 0 && content.getLayoutParams().width != width) {
                content.getLayoutParams().width = width;
                content.requestLayout();
            }
        });
        return scroll;
    }

    private void brand() {
        LinearLayout row = ui.row();
        FrameLayout stamp = new FrameLayout(this);
        stamp.setBackground(ui.shape(GREEN, 11, 0));
        stamp.addView(ui.icon("brand", LIME),
                new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
        row.addView(stamp, new LinearLayout.LayoutParams(ui.dp(35), ui.dp(35)));
        ui.space(row, 9);
        row.addView(ui.text("食刻", 20, GREEN, true));
        body.addView(row);
        ui.gap(body, 21);
    }

    private void navigationBar() {
        LinearLayout bottom = ui.column();
        bottom.setBackgroundColor(WHITE);
        ui.line(bottom);
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            int destination = i;
            boolean selected = tab == i || (tab == RECOMMEND && i == DIARY);
            LinearLayout item = ui.column();
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(ui.dp(55));
            item.setBackground(ui.ripple(selected ? PALE : WHITE, 16, 0));
            int color = selected ? GREEN : MUTED;
            item.addView(ui.icon(TAB_ICONS[i], color), new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
            ui.gap(item, 3);
            TextView label = ui.text(TAB_NAMES[i], 12, color, selected);
            label.setGravity(Gravity.CENTER);
            item.addView(label);
            item.setContentDescription(TAB_NAMES[i]);
            item.setSelected(selected);
            item.setOnClickListener(v -> { if (destination != tab) navigate(destination); });
            item.setFocusable(true);
            ui.weight(row, item);
            if (i < TAB_NAMES.length - 1) ui.space(row, 6);
        }
        bottom.addView(row);
        root.addView(bottom);
    }

    private void title(String heading, String subheading) {
        body.addView(ui.text(heading, 32, INK, true));
        if (!subheading.isEmpty()) {
            ui.gap(body, 7);
            body.addView(ui.text(subheading, 14, MUTED, false));
        }
        ui.gap(body, 17);
    }

    private void diary() {
        LinearLayout days = ui.row();
        TextView previous = ui.button("‹", false, v -> { day = day.minusDays(1); render(); });
        previous.setContentDescription("前一天");
        days.addView(previous, new LinearLayout.LayoutParams(ui.dp(48), -2));
        ui.space(days, 7);
        TextView date = ui.button(day.format(DAY_LABEL) + "  ▾", false, v -> pickDate());
        date.setContentDescription("选择日期 " + day.format(DAY_LABEL));
        ui.weight(days, date);
        ui.space(days, 7);
        TextView next = ui.button("›", false, v -> { day = day.plusDays(1); render(); });
        next.setContentDescription("后一天");
        days.addView(next, new LinearLayout.LayoutParams(ui.dp(48), -2));
        body.addView(days);
        ui.gap(body, 13);

        List<Journal.Entry> entries = journal.entries(day);
        Nutrition.Amount sum = ZERO;
        for (Journal.Entry entry : entries) sum = sum.plus(entry.amount);
        energyCard(sum);
        ui.gap(body, 12);
        macroCards(sum);
        ui.gap(body, 23);

        LinearLayout heading = ui.row();
        ui.weight(heading, ui.text("饮食记录", 23, INK, true));
        heading.addView(ui.button("＋ 添加", true, v -> navigate(ADD)));
        body.addView(heading);
        ui.gap(body, 10);
        if (entries.isEmpty()) {
            LinearLayout card = ui.card(WHITE, 18);
            card.addView(ui.text("这一天还没有记录", 16, INK, true));
            ui.gap(card, 5);
            card.addView(ui.text("可以搜索食物，或直接输入热量。", 13, MUTED, false));
            body.addView(card);
            return;
        }
        LinearLayout card = ui.card(WHITE, 14);
        for (int i = 0; i < entries.size(); i++) {
            if (i != 0) ui.line(card);
            addEntryRow(card, entries.get(i));
        }
        body.addView(card);
    }

    private void pickDate() {
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, date) -> {
            day = LocalDate.of(year, month + 1, date);
            render();
        }, day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth());
        picker.show();
    }

    private void energyCard(Nutrition.Amount total) {
        LinearLayout card = ui.card(GREEN, 18);
        LinearLayout summary = ui.row();
        LinearLayout numbers = ui.column();
        numbers.addView(ui.text("已摄入热量", 14, LIME, true));
        ui.gap(numbers, 7);
        TextView calories = ui.text(rounded(total.kcal), 40, Color.WHITE, true);
        calories.setTypeface(android.graphics.Typeface.create("sans-serif-condensed-medium", 0));
        numbers.addView(calories);
        ui.gap(numbers, 5);
        String caption = "千卡";
        if (goal != null) caption += "  /  目标 " + rounded(goal.daily.kcal) + " 千卡";
        numbers.addView(ui.text(caption, 13, 0xffe1ebdc, false));
        ui.weight(summary, numbers);
        if (goal != null) {
            ui.space(summary, 9);
            double ratio = total.kcal / goal.daily.kcal;
            FrameLayout ring = new FrameLayout(this);
            ring.addView(ui.ring(ratio), new FrameLayout.LayoutParams(-1, -1));
            TextView percent = ui.text(Math.round(ratio * 100) + "%", 15, LIME, true);
            percent.setGravity(Gravity.CENTER);
            ring.addView(percent, new FrameLayout.LayoutParams(-1, -1));
            summary.addView(ring, new LinearLayout.LayoutParams(ui.dp(81), ui.dp(81)));
        }
        card.addView(summary);
        ui.gap(card, 13);
        if (goal == null) {
            TextView setup = ui.button("设置每日目标", false, v -> openGoalSettings());
            card.addView(setup, new LinearLayout.LayoutParams(-2, -2));
        } else {
            double remaining = goal.daily.kcal - total.kcal;
            String status = remaining >= 0 ? "还可摄入 " : "已超出 ";
            card.addView(ui.text(status + rounded(Math.abs(remaining)) + " 千卡", 14, LIME, true));
        }
        body.addView(card);
    }

    private void macroCards(Nutrition.Amount total) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        for (int i = 0; i < Nutrition.NAMES.length; i++) {
            int nutrient = i;
            String name = Nutrition.NAMES[i];
            String amount = decimal(total.grams[i]) + " 克";
            LinearLayout card = ui.card(WHITE, 10);
            card.setBackground(ui.ripple(WHITE, 21, LINE));
            View bar = new View(this);
            bar.setBackground(ui.shape(MACRO_COLORS[i], 3, 0));
            card.addView(bar, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(3)));
            ui.gap(card, 7);
            LinearLayout heading = ui.row();
            ui.weight(heading, ui.text(name, 12, MUTED, true));
            heading.addView(ui.text("›", 14, GREEN, true));
            card.addView(heading);
            ui.gap(card, 5);
            card.addView(ui.text(amount, 16, INK, true));
            String spoken = name + "，" + amount;
            if (goal != null) {
                ui.gap(card, 4);
                String target = "目标 " + decimal(goal.daily.grams[i]) + " 克";
                card.addView(ui.text(target, 11, MUTED, false));
                spoken += "，" + target;
            }
            card.setContentDescription(spoken + "，查看推荐食物");
            card.setOnClickListener(v -> {
                recommendedNutrient = nutrient;
                navigate(RECOMMEND);
            });
            card.setFocusable(true);
            ui.weight(row, card);
            if (i < Nutrition.NAMES.length - 1) ui.space(row, 6);
        }
        body.addView(row);
    }

    private void recommendedFoods() {
        String name = Nutrition.NAMES[recommendedNutrient];
        title(name + "推荐食物", "来自已记录的食物，按" + name + "含量从高到低排列。");
        LinearLayout card = ui.card(WHITE, 14);
        RecommendationList list = new RecommendationList(card, recommendedNutrient);
        LinearLayout modes = ui.row();
        TextView weight = ui.button("按克重比", false, null);
        TextView calories = ui.button("按热量比", false, null);
        weight.setOnClickListener(v -> {
            list.setBasis(false);
            styleChoice(weight, !recommendByCalories);
            styleChoice(calories, recommendByCalories);
        });
        calories.setOnClickListener(v -> {
            list.setBasis(true);
            styleChoice(weight, !recommendByCalories);
            styleChoice(calories, recommendByCalories);
        });
        styleChoice(weight, !recommendByCalories);
        styleChoice(calories, recommendByCalories);
        ui.weight(modes, weight);
        ui.space(modes, 7);
        ui.weight(modes, calories);
        body.addView(modes);
        ui.gap(body, 10);
        body.addView(card);
        list.setBasis(recommendByCalories);
    }

    private void styleChoice(TextView button, boolean selected) {
        button.setSelected(selected);
        button.setBackground(ui.ripple(selected ? GREEN : PALE, 14, 0));
        button.setTextColor(selected ? Color.WHITE : GREEN);
    }

    private enum RecommendationBasis {
        WEIGHT("每 100 克", "每 100 克含 "),
        PORTION("直接记录 · 上次食用量", "上次记录含 ");

        final String heading;
        final String detailPrefix;

        RecommendationBasis(String heading, String detailPrefix) {
            this.heading = heading;
            this.detailPrefix = detailPrefix;
        }
    }

    private static final class RecordedRecommendation {
        final Journal.Entry entry;
        final FoodCatalog.Food food;
        final RecommendationBasis basis;
        final double grams;
        final double kcal;
        final boolean estimated;

        RecordedRecommendation(Journal.Entry entry, FoodCatalog.Food food, int nutrient) {
            this.entry = entry;
            this.food = food;
            Journal.Packaging packaging = entry.packaging;
            if (food != null) {
                basis = RecommendationBasis.WEIGHT;
                grams = food.perHundred.grams[nutrient];
                kcal = food.perHundred.kcal;
                estimated = false;
            } else if (packaging != null && packaging.grams > 0) {
                basis = RecommendationBasis.WEIGHT;
                double scale = 100 / packaging.basisGrams;
                Double labelGrams = packaging.label.grams[nutrient];
                grams = labelGrams != null ? labelGrams * scale : entry.amount.grams[nutrient] / packaging.grams * 100;
                kcal = packaging.label.kcal * scale;
                estimated = labelGrams == null;
            } else {
                basis = RecommendationBasis.PORTION;
                grams = entry.amount.grams[nutrient];
                kcal = entry.amount.kcal;
                estimated = (entry.estimated & (1 << nutrient)) != 0;
            }
        }

        double perHundredCalories() {
            return kcal > 0 ? grams / kcal * 100 : Double.NaN;
        }
    }

    private final class RecommendationList {
        private final LinearLayout card;
        private final List<RecordedRecommendation> recorded = new ArrayList<>();
        private final List<RecordedRecommendation> foods = new ArrayList<>();
        private int page;

        RecommendationList(LinearLayout card, int nutrient) {
            this.card = card;
            for (Journal.Entry entry : journal.recordedFoods()) {
                FoodCatalog.Food food = entry.foodId == null ? null : catalog.byId(entry.foodId);
                RecordedRecommendation item = new RecordedRecommendation(entry, food, nutrient);
                if (Double.isFinite(item.grams) && item.grams > 0) recorded.add(item);
            }
        }

        void setBasis(boolean byCalories) {
            recommendByCalories = byCalories;
            page = 0;
            foods.clear();
            if (byCalories) {
                for (RecordedRecommendation item : recorded) {
                    if (Double.isFinite(item.perHundredCalories())) foods.add(item);
                }
                foods.sort(Comparator.comparingDouble(RecordedRecommendation::perHundredCalories).reversed());
            } else {
                foods.addAll(recorded);
                foods.sort(Comparator.comparing((RecordedRecommendation item) -> item.basis)
                        .thenComparing(Comparator.comparingDouble((RecordedRecommendation item) -> item.grams).reversed()));
            }
            show();
        }

        void show() {
            card.removeAllViews();
            if (foods.isEmpty()) {
                String message = recommendByCalories ? "暂无可按热量换算的食物。" : "记录过的食物中暂无该营养素的数据。";
                card.addView(ui.text(message, 14, MUTED, false));
                return;
            }
            if (recommendByCalories) card.addView(ui.text("每 100 千卡", 13, MUTED, true));
            int first = page * FOOD_PAGE_SIZE;
            int end = Math.min(first + FOOD_PAGE_SIZE, foods.size());
            RecommendationBasis basis = null;
            for (RecordedRecommendation item : foods.subList(first, end)) {
                if (!recommendByCalories && basis != item.basis) {
                    basis = item.basis;
                    if (card.getChildCount() > 0) ui.gap(card, 10);
                    card.addView(ui.text(basis.heading, 13, MUTED, true));
                }
                String name = item.food == null ? item.entry.name : item.food.name;
                boolean byWeight = item.basis == RecommendationBasis.WEIGHT;
                double amount = recommendByCalories ? item.perHundredCalories() : item.grams;
                String grams = decimal(amount);
                String metric = grams + " 克" + (item.estimated ? "（估算）" : "");
                String detail = recommendByCalories
                        ? byWeight ? "每 100 千卡相当于 " + decimal(100 / item.kcal * 100) + " 克" : "重量未记录"
                        : (byWeight ? "每 100 克 " : "上次记录 ") + rounded(item.kcal) + " 千卡";
                String prefix = recommendByCalories ? "每 100 千卡含 " : item.basis.detailPrefix;
                LinearLayout row = foodResultRow(name, detail, metric, () -> select(item));
                row.setContentDescription(name + "，" + prefix + metric + "，" + detail);
                if (card.getChildCount() > 0) ui.line(card);
                card.addView(row);
            }
            if (foods.size() > FOOD_PAGE_SIZE) {
                addPagination(card, page, foods.size(), nextPage -> {
                    page = nextPage;
                    show();
                });
            }
        }

        private void select(RecordedRecommendation item) {
            if (item.food != null) {
                openServing(item.food);
                return;
            }
            openRecordPage("记录食物", new QuickForm(item.entry).card);
        }
    }

    private void addEntryRow(LinearLayout card, Journal.Entry entry) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(52));
        row.setPadding(0, ui.dp(8), 0, ui.dp(8));
        row.setBackground(ui.ripple(WHITE, 8, 0));
        LinearLayout details = ui.column();
        details.addView(ui.text(entryTitle(entry), 14, INK, true));
        ui.gap(details, 5);
        String metrics = "蛋白 " + decimal(entry.amount.grams[0]) + " · 脂肪 "
                + decimal(entry.amount.grams[1]) + " · 碳水 " + decimal(entry.amount.grams[2]) + " 克";
        if (entry.estimated != 0) metrics += " · 含估算";
        details.addView(ui.text(metrics, 12, MUTED, false));
        ui.weight(row, details);
        ui.space(row, 6);
        TextView calories = ui.text(rounded(entry.amount.kcal) + " 千卡  ›", 15, GREEN, true);
        calories.setSingleLine(true);
        row.addView(calories);
        row.setOnClickListener(v -> entryOptions(entry));
        row.setFocusable(true);
        card.addView(row);
    }

    private void entryOptions(Journal.Entry entry) {
        new AlertDialog.Builder(this).setTitle(entryTitle(entry)).setItems(new String[]{"编辑", "再来一份", "删除"}, (dialog, index) -> {
            if (index == 0) {
                editRecord(entry);
            } else if (index == 1) {
                repeatRecordToday(entry);
            } else {
                new AlertDialog.Builder(this).setMessage("删除这条饮食记录？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (confirmation, button) -> {
                            try {
                                journal.delete(entry.id);
                                render();
                            } catch (SQLiteException error) {
                                Toast.makeText(this, "删除失败，请重试", Toast.LENGTH_SHORT).show();
                            }
                        }).show();
            }
        }).show();
    }

    private void repeatRecordToday(Journal.Entry entry) {
        LocalDate today = LocalDate.now();
        try {
            journal.save(today, new Journal.Entry(0, entry.name, entry.amount, entry.estimated,
                    entry.foodId, entry.serving, entry.energyUnit, entry.packaging));
        } catch (SQLiteException error) {
            Toast.makeText(this, "添加失败，请重试", Toast.LENGTH_SHORT).show();
            return;
        }
        if (today.equals(day)) render();
        Toast.makeText(this, "已添加到今天的饮食记录", Toast.LENGTH_SHORT).show();
    }

    private String entryTitle(Journal.Entry entry) {
        FoodCatalog.Food food = entry.foodId == null ? null : catalog.byId(entry.foodId);
        return food == null ? entry.name : food.name;
    }

    private void editRecord(Journal.Entry entry) {
        editing = entry;
        FoodCatalog.Food food = entry.foodId == null ? null : catalog.byId(entry.foodId);
        openRecordPage("编辑记录", food == null ? new QuickForm(entry).card : servingForm(food));
    }

    private LinearLayout recordForm() {
        LinearLayout content = ui.column();
        LinearLayout modes = ui.row();
        LinearLayout search = ui.card(WHITE, 14);
        new SearchForm(search).show();
        LinearLayout quick = new QuickForm(null).card;
        quick.setVisibility(View.GONE);
        TextView searchTab = ui.button("搜索食物", true, null);
        TextView quickTab = ui.button("直接记热量", false, null);
        searchTab.setSelected(true);
        searchTab.setOnClickListener(v -> switchRecordMode(searchTab, quickTab, search, quick));
        quickTab.setOnClickListener(v -> switchRecordMode(quickTab, searchTab, quick, search));
        ui.weight(modes, searchTab);
        ui.space(modes, 7);
        ui.weight(modes, quickTab);
        content.addView(modes);
        ui.gap(content, 10);
        content.addView(search);
        content.addView(quick);
        return content;
    }

    private void switchRecordMode(TextView active, TextView inactive, LinearLayout show, LinearLayout hide) {
        if (active.isSelected()) return;
        hideKeyboard();
        focusPage();
        styleChoice(active, true);
        styleChoice(inactive, false);
        hide.setVisibility(View.GONE);
        show.setVisibility(View.VISIBLE);
    }

    private final class SearchForm {
        private final LinearLayout card;
        private final LinearLayout content = ui.column();
        private final EditText query = ui.input("搜索食物", "例如 米饭、鸡胸肉、banana", "", TEXT, 90);
        private final TextView subtitle = ui.text("", 13, MUTED, true);
        private final LinearLayout results = ui.column();
        private final List<FoodCatalog.Food> history = new ArrayList<>();
        private List<FoodCatalog.Food> matches = history;
        private int page;

        SearchForm(LinearLayout card) {
            this.card = card;
            for (String id : journal.addedFoodIds()) {
                FoodCatalog.Food food = catalog.byId(id);
                if (food != null) history.add(food);
            }
            content.addView(query);
            ui.gap(content, 13);
            content.addView(subtitle);
            ui.gap(content, 6);
            content.addView(results);
            watch(query, () -> {
                page = 0;
                String text = value(query);
                matches = text.isEmpty() ? history : catalog.search(text);
                refresh();
            });
        }

        void show() {
            card.removeAllViews();
            card.addView(content);
            refresh();
        }

        private void refresh() {
            boolean showingHistory = value(query).isEmpty();
            subtitle.setText(showingHistory ? "添加过的食物" : matches.isEmpty() ? "没有找到匹配的食物" : "搜索结果");
            results.removeAllViews();
            if (matches.isEmpty()) {
                String message = showingHistory ? "暂无历史食物。搜索并保存后会显示在这里。"
                        : "试试食物的别名或英文名称，也可以直接记热量。";
                results.addView(ui.text(message, 13, MUTED, false));
                return;
            }
            int first = page * FOOD_PAGE_SIZE;
            int end = Math.min(first + FOOD_PAGE_SIZE, matches.size());
            for (FoodCatalog.Food food : matches.subList(first, end)) {
                String metric = rounded(food.perHundred.kcal) + " 千卡";
                LinearLayout result = foodResultRow(food.name, null, metric, () -> openServing(food));
                result.setContentDescription(food.name + "，每 100 克 " + metric);
                if (showingHistory) result.setOnLongClickListener(v -> confirmHistoryRemoval(food));
                ui.line(results);
                results.addView(result);
            }
            if (matches.size() > FOOD_PAGE_SIZE) {
                addPagination(results, page, matches.size(), nextPage -> {
                    page = nextPage;
                    refresh();
                });
            }
            ui.gap(results, 5);
            results.addView(ui.text("热量按每 100 克显示。", 12, MUTED, false));
        }

        private boolean confirmHistoryRemoval(FoodCatalog.Food food) {
            hideKeyboard();
            new AlertDialog.Builder(MainActivity.this).setTitle("删除历史食物？")
                    .setMessage(food.name + "\n日记中的记录会保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> {
                        try {
                            journal.hideAddedFood(food.id);
                            history.remove(food);
                            page = Math.min(page, Math.max(0, history.size() - 1) / FOOD_PAGE_SIZE);
                            refresh();
                        } catch (SQLiteException failure) {
                            Toast.makeText(MainActivity.this, "删除失败，请重试", Toast.LENGTH_SHORT).show();
                        }
                    }).show();
            return true;
        }
    }

    private LinearLayout foodResultRow(String foodName, String detail, String metric, Runnable select) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(50));
        row.setPadding(ui.dp(2), ui.dp(8), 0, ui.dp(8));
        row.setBackground(ui.ripple(WHITE, 8, 0));
        TextView name = ui.text(foodName, 14, INK, true);
        name.setMaxLines(3);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout label = ui.column();
        label.addView(name);
        if (detail != null) {
            ui.gap(label, 4);
            label.addView(ui.text(detail, 12, MUTED, false));
        }
        ui.weight(row, label);
        ui.space(row, 7);
        row.addView(ui.text(metric + " ›", 13, GREEN, true));
        row.setOnClickListener(v -> {
            hideKeyboard();
            select.run();
        });
        row.setFocusable(true);
        return row;
    }

    private void addPagination(LinearLayout results, int page, int total, IntConsumer changePage) {
        int pages = (total - 1) / FOOD_PAGE_SIZE + 1;
        IntConsumer selectPage = nextPage -> {
            if (nextPage < 0 || nextPage >= pages) return;
            hideKeyboard();
            focusPage();
            changePage.accept(nextPage);
            results.post(() -> results.requestRectangleOnScreen(new Rect(0, 0, results.getWidth(), ui.dp(50))));
        };
        LinearLayout controls = ui.row();
        TextView previous = ui.button("上一页", false, v -> selectPage.accept(page - 1));
        TextView next = ui.button("下一页", false, v -> selectPage.accept(page + 1));
        previous.setEnabled(page > 0);
        next.setEnabled(page + 1 < pages);
        if (!previous.isEnabled()) previous.setAlpha(.45f);
        if (!next.isEnabled()) next.setAlpha(.45f);
        TextView position = ui.text("第 " + (page + 1) + " / " + pages + " 页", 13, MUTED, false);
        position.setGravity(Gravity.CENTER);
        ui.weight(controls, previous);
        ui.weight(controls, position);
        ui.weight(controls, next);
        ui.gap(results, 10);
        results.addView(controls);
    }

    private void openServing(FoodCatalog.Food food) {
        openRecordPage("记录食物", servingForm(food));
    }

    private LinearLayout servingForm(FoodCatalog.Food food) {
        LinearLayout card = ui.card(WHITE, 14);
        card.addView(ui.text(food.name, 18, INK, true));
        ui.gap(card, 12);
        String initial = editing == null ? "100" : inputNumber(editing.serving);
        EditText serving = labeledInput(card, "食物重量（克）", "100", initial, NUMBER, 12);
        ui.gap(card, 11);
        TextView summary = ui.text("", 14, GREEN, true);
        card.addView(summary);
        TextView error = errorText(card);
        Runnable update = () -> {
            try {
                double grams = read(serving, "食物重量", .1, 50000);
                summary.setText(amountSummary(food.perHundred.scale(grams / 100)));
            } catch (IllegalArgumentException validation) {
                summary.setText("输入重量后查看热量和营养。");
            }
        };
        watch(serving, update);
        update.run();
        ui.gap(card, 12);
        card.addView(ui.button(editing == null ? "保存记录" : "保存修改", true, v -> {
            try {
                double grams = read(serving, "食物重量", .1, 50000);
                saveEntry(food.name, food.perHundred.scale(grams / 100), 0, food.id, grams, 0, null);
            } catch (IllegalArgumentException validation) {
                showError(error, validation.getMessage());
            } catch (SQLiteException failure) {
                showError(error, "记录保存失败，请重试。");
            }
        }));
        return card;
    }

    private final class QuickForm {
        final LinearLayout card = ui.card(WHITE, 14);
        private final EditText name;
        private final LinearLayout nameRow = ui.row();
        private final ListPopupWindow historyMenu = new ListPopupWindow(MainActivity.this);
        private final Spinner unit;
        private final LinearLayout directEnergy = ui.column();
        private final LinearLayout packageEnergy = ui.column();
        private final LinearLayout directMacros = ui.column();
        private final LinearLayout packageFields = ui.column();
        private final EditText calories;
        private final EditText packageCalories;
        private final EditText packageWeight;
        private final EditText[] macros;
        private final EditText[] packageMacros;
        private final TextView packageButton;
        private final TextView basisButton;
        private final TextView packageEnergyLabel = ui.text("", 12, MUTED, true);
        private final TextView packageMacroLabel = ui.text("", 14, INK, true);
        private final TextView converted;
        private final TextView preview;
        private final TextView error;
        private List<Journal.Entry> history;
        private boolean restoring;
        private boolean packaged;
        private int displayedUnit;
        private double basisGrams = Nutrition.DEFAULT_LABEL_GRAMS;

        QuickForm(Journal.Entry initial) {
            String nameLabel = "食物名称（选填）";
            TextView caption = ui.text(nameLabel, 12, MUTED, true);
            name = ui.input(nameLabel, "例如 鸡肉三明治", "", TEXT, 100);
            name.setId(View.generateViewId());
            caption.setLabelFor(name.getId());
            card.addView(caption);
            ui.gap(card, 5);
            ui.weight(nameRow, name);
            ui.space(nameRow, 6);
            TextView historyButton = ui.button("▾", false, v -> {
                if (historyMenu.isShowing()) historyMenu.dismiss();
                else {
                    name.requestFocus();
                    showHistory(true);
                }
            });
            historyButton.setContentDescription("历史食物");
            nameRow.addView(historyButton, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            card.addView(nameRow);
            ui.gap(card, 10);
            packageButton = ui.button("包装食品", false, v -> togglePackaged());
            LinearLayout packageActions = ui.row();
            packageActions.addView(packageButton, new LinearLayout.LayoutParams(-2, -2));
            ui.space(packageActions, 7);
            basisButton = ui.button("", false, v -> editLabelBasis());
            basisButton.setTextSize(12);
            basisButton.setMinHeight(ui.dp(40));
            packageActions.addView(basisButton, new LinearLayout.LayoutParams(-2, -2));
            card.addView(packageActions);
            ui.gap(card, 12);

            LinearLayout energy = ui.row();
            energy.setGravity(Gravity.TOP);
            calories = labeledInput(directEnergy, "热量", "例如 1800", "", NUMBER, ENERGY_LENGTH);
            packageCalories = labeledInput(packageEnergy, packageEnergyLabel, "例如 1800", "", NUMBER, ENERGY_LENGTH);
            ui.weight(energy, directEnergy);
            ui.weight(energy, packageEnergy);
            ui.space(energy, 7);
            LinearLayout unitField = ui.column();
            unitField.addView(ui.text("热量单位", 12, MUTED, true));
            ui.gap(unitField, 5);
            unit = spinner("热量单位", ENERGY_UNITS, 0);
            unitField.addView(unit, new LinearLayout.LayoutParams(-1, ui.dp(48)));
            energy.addView(unitField, new LinearLayout.LayoutParams(ui.dp(101), -2));
            card.addView(energy);
            ui.gap(card, 12);

            packageWeight = labeledInput(packageFields, "食用重量（克）", "例如 150", "", NUMBER, PORTION_LENGTH);
            ui.gap(packageFields, 8);
            converted = ui.text("", 14, GREEN, true);
            packageFields.addView(converted);
            ui.gap(packageFields, 12);
            packageMacros = macroFields(packageFields, packageMacroLabel);
            card.addView(packageFields);

            macros = macroFields(directMacros, ui.text("营养素（克，选填）", 14, INK, true));
            card.addView(directMacros);

            ui.gap(card, 11);
            preview = ui.text("", 13, MUTED, false);
            card.addView(preview);
            error = errorText(card);
            ui.gap(card, 12);
            card.addView(ui.button(editing == null ? "保存记录" : "保存修改", true, v -> save()));

            historyMenu.setAnchorView(nameRow);
            historyMenu.setBackgroundDrawable(ui.shape(WHITE, 13, LINE));
            historyMenu.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NEEDED);
            historyMenu.setOnItemClickListener((parent, view, position, id) -> {
                Journal.Entry entry = (Journal.Entry) parent.getItemAtPosition(position);
                historyMenu.dismiss();
                restoreEntry(entry);
                hideKeyboard();
                focusPage();
            });
            View.OnFocusChangeListener nameStyle = name.getOnFocusChangeListener();
            name.setOnFocusChangeListener((v, focused) -> {
                nameStyle.onFocusChange(v, focused);
                if (!focused) historyMenu.dismiss();
            });
            updateLabelBasis();
            updateModeViews();
            unit.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int selected, long id) {
                    if (selected == displayedUnit) return;
                    int previous = displayedUnit;
                    updateEnergyUnit(selected);
                    changeEnergyUnit(calories, previous, selected);
                    changeEnergyUnit(packageCalories, previous, selected);
                    refresh();
                }

                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
            watch(name, () -> {
                refresh();
                if (!restoring && name.hasFocus()) showHistory(false);
            });
            for (EditText field : new EditText[]{calories, packageCalories, packageWeight}) watch(field, this::refresh);
            for (EditText field : macros) watch(field, this::refresh);
            for (EditText field : packageMacros) watch(field, this::refresh);
            if (initial == null) refresh();
            else restoreEntry(initial);
        }

        private void editLabelBasis() {
            hideKeyboard();
            LinearLayout content = ui.column();
            ui.allPadding(content, 18);
            EditText weight = labeledInput(content, "标签克重（克）", "例如 30", inputNumber(basisGrams),
                    NUMBER, PORTION_LENGTH);
            ui.gap(content, 8);
            content.addView(ui.text("表单中的数值将按新的标签克重计算。", 13, MUTED, false));
            TextView validationError = errorText(content);
            AlertDialog dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle("修改标签克重")
                    .setView(content)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确定", null)
                    .create();
            dialog.show();
            weight.requestFocus();
            weight.selectAll();
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    double grams = read(weight, "标签克重", 0, 1000000);
                    if (grams == 0) throw new IllegalArgumentException("标签克重应大于 0。");
                    basisGrams = grams;
                    updateLabelBasis();
                    refresh();
                    dialog.dismiss();
                } catch (IllegalArgumentException validation) {
                    showError(validationError, validation.getMessage());
                }
            });
        }

        private void updateLabelBasis() {
            String basis = "每 " + inputNumber(basisGrams) + " 克";
            basisButton.setText(basis);
            basisButton.setContentDescription("修改标签克重，当前" + basis);
            packageEnergyLabel.setText(basis + "热量");
            packageCalories.setContentDescription(packageEnergyLabel.getText());
            packageMacroLabel.setText(basis + "营养素（克，选填）");
        }

        private void showHistory(boolean requested) {
            try {
                if (history == null) history = journal.history();
            } catch (SQLiteException failure) {
                if (requested) showError(error, "历史记录读取失败，请重试。");
                return;
            }
            List<Journal.Entry> matches = Journal.matchHistory(history, value(name), 6);
            if (matches.isEmpty()) {
                historyMenu.dismiss();
                if (requested) Toast.makeText(MainActivity.this,
                        history.isEmpty() ? "暂无食物名称历史" : "没有匹配的历史食物", Toast.LENGTH_SHORT).show();
                return;
            }
            historyMenu.setAdapter(new ArrayAdapter<Journal.Entry>(MainActivity.this,
                    android.R.layout.simple_list_item_1, matches) {
                @Override public View getView(int position, View reused, ViewGroup parent) {
                    Journal.Entry entry = getItem(position);
                    LinearLayout row = ui.column();
                    ui.allPadding(row, 10);
                    TextView title = ui.text(entry.name, 14, INK, true);
                    title.setMaxLines(2);
                    title.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(title);
                    ui.gap(row, 4);
                    row.addView(ui.text((entry.packaging == null ? "" : "包装食品 · ")
                            + rounded(entry.amount.kcal) + " 千卡", 12, MUTED, false));
                    return row;
                }
            });
            historyMenu.setWidth(nameRow.getWidth());
            historyMenu.show();
        }

        private void restoreEntry(Journal.Entry entry) {
            restoring = true;
            String title = entry.name.equals("快速记录") ? "" : entry.name;
            name.setText(title);
            name.setSelection(name.length());
            updateEnergyUnit(entry.energyUnit);
            unit.setSelection(displayedUnit);

            Journal.Packaging packaging = entry.packaging;
            packaged = packaging != null;
            basisGrams = packaged ? packaging.basisGrams : Nutrition.DEFAULT_LABEL_GRAMS;
            updateLabelBasis();
            calories.setText(packaged ? "" : inputAmount(energyInUnit(entry.amount.kcal, displayedUnit), ENERGY_LENGTH));
            packageCalories.setText(packaged
                    ? inputAmount(energyInUnit(packaging.label.kcal, displayedUnit), ENERGY_LENGTH) : "");
            packageWeight.setText(packaged ? inputAmount(packaging.grams, PORTION_LENGTH) : "");
            for (int i = 0; i < macros.length; i++) {
                macros[i].setText(packaged || (entry.estimated & (1 << i)) != 0
                        ? "" : inputAmount(entry.amount.grams[i], MACRO_LENGTH));
                Double grams = packaged ? packaging.label.grams[i] : null;
                packageMacros[i].setText(grams == null ? "" : inputAmount(grams, MACRO_LENGTH));
            }
            updateModeViews();
            restoring = false;
            refresh();
        }

        private void updateEnergyUnit(int selected) {
            displayedUnit = selected;
            String hint = selected == 0 ? "例如 1800" : "例如 450";
            calories.setHint(hint);
            packageCalories.setHint(hint);
        }

        private void togglePackaged() {
            if (packaged) {
                try {
                    Nutrition.QuickAmount portion = actualAmount(readPackaging());
                    calories.setText(inputAmount(energyInUnit(portion.kcal, displayedUnit), ENERGY_LENGTH));
                    for (int i = 0; i < macros.length; i++) {
                        Double grams = portion.grams[i];
                        macros[i].setText(grams == null ? "" : inputAmount(grams, MACRO_LENGTH));
                    }
                } catch (IllegalArgumentException incompleteLabel) {
                    // Restore the prior direct inputs when there is no valid result to carry over.
                }
            }
            packaged = !packaged;
            hideKeyboard();
            packageButton.requestFocus();
            updateModeViews();
            refresh();
        }

        private void updateModeViews() {
            packageButton.setText(packaged ? "返回直接输入" : "包装食品");
            basisButton.setVisibility(packaged ? View.VISIBLE : View.GONE);
            directEnergy.setVisibility(packaged ? View.GONE : View.VISIBLE);
            directMacros.setVisibility(packaged ? View.GONE : View.VISIBLE);
            packageEnergy.setVisibility(packaged ? View.VISIBLE : View.GONE);
            packageFields.setVisibility(packaged ? View.VISIBLE : View.GONE);
        }

        private Nutrition.QuickAmount actualAmount(Journal.Packaging packaging) {
            if (packaging == null) {
                return new Nutrition.QuickAmount(readKcal(calories, displayedUnit, "热量"), macroInputs(macros));
            }
            return packaging.label.forPortion(packaging.grams, packaging.basisGrams);
        }

        private Journal.Packaging readPackaging() {
            if (!packaged) return null;
            double kcal = readKcal(packageCalories, displayedUnit, packageEnergyLabel.getText().toString());
            double grams = read(packageWeight, "食用重量", 0, 1000000);
            return new Journal.Packaging(new Nutrition.QuickAmount(kcal, macroInputs(packageMacros)), grams, basisGrams);
        }

        private void refresh() {
            if (restoring) return;
            error.setVisibility(View.GONE);
            preview.setVisibility(View.VISIBLE);
            try {
                Nutrition.QuickAmount actual = actualAmount(readPackaging());
                FoodCatalog.Food knownFood = catalog.exact(value(name));
                double[] shares = knownFood == null ? null : Nutrition.shares(knownFood.perHundred);
                Nutrition.Estimate result = estimateQuick(actual, shares);
                if (packaged) {
                    converted.setTextColor(GREEN);
                    converted.setText("实际热量 " + rounded(actual.kcal) + " 千卡");
                }
                if (result.estimatedMask == 0) {
                    preview.setText(packaged ? macroSummary(result.amount) : "将按输入值保存。");
                    return;
                }
                String source = shares == null ? "食物库常见食物平均比例" : knownFood.name;
                StringBuilder estimated = new StringBuilder();
                for (int i = 0; i < macros.length; i++) {
                    boolean isEstimated = (result.estimatedMask & (1 << i)) != 0;
                    if (!packaged && !isEstimated) continue;
                    if (estimated.length() != 0) estimated.append(" · ");
                    estimated.append(Nutrition.NAMES[i]).append(" ")
                            .append(decimal(result.amount.grams[i])).append(" 克");
                    if (packaged && isEstimated) estimated.append("（估算）");
                }
                preview.setText("按「" + source + "」估算空白项\n" + estimated);
            } catch (IllegalArgumentException validation) {
                if (packaged) {
                    converted.setTextColor(MUTED);
                    converted.setText(validation.getMessage());
                    preview.setVisibility(View.GONE);
                } else {
                    preview.setText("留空项会用食物库的平均供能比例估算。若名称匹配食物库，则优先使用该食物的比例。");
                }
            }
        }

        private void save() {
            try {
                Journal.Packaging packaging = readPackaging();
                Nutrition.QuickAmount actual = actualAmount(packaging);
                String label = value(name);
                FoodCatalog.Food knownFood = catalog.exact(label);
                Nutrition.Estimate result = estimateQuick(actual,
                        knownFood == null ? null : Nutrition.shares(knownFood.perHundred));
                saveEntry(label.isEmpty() ? "快速记录" : label, result.amount, result.estimatedMask,
                        null, 0, displayedUnit, packaging);
            } catch (IllegalArgumentException validation) {
                showError(error, validation.getMessage());
            } catch (SQLiteException failure) {
                showError(error, "记录保存失败，请重试。");
            }
        }
    }

    private EditText[] macroFields(LinearLayout section, TextView heading) {
        section.addView(heading);
        ui.gap(section, 7);
        LinearLayout fields = ui.row();
        fields.setGravity(Gravity.TOP);
        EditText[] macros = new EditText[Nutrition.NAMES.length];
        for (int i = 0; i < macros.length; i++) {
            LinearLayout field = ui.column();
            macros[i] = labeledInput(field, Nutrition.NAMES[i], "估算", "", NUMBER, MACRO_LENGTH);
            ui.weight(fields, field);
            if (i != macros.length - 1) ui.space(fields, 6);
        }
        section.addView(fields);
        return macros;
    }

    private Nutrition.Estimate estimateQuick(Nutrition.QuickAmount actual, double[] shares) {
        return Nutrition.estimate(actual.kcal, actual.grams, shares == null ? catalog.averageShares : shares);
    }

    private static void changeEnergyUnit(EditText field, int from, int to) {
        if (value(field).isEmpty()) return;
        try {
            double kcal = readKcal(field, from, "热量");
            field.setText(inputAmount(energyInUnit(kcal, to), ENERGY_LENGTH));
            field.setSelection(field.length());
        } catch (IllegalArgumentException invalidNumber) {
            // Leave invalid input available for correction.
        }
    }

    private static double readKcal(EditText field, int unit, String label) {
        double maxKcal = Nutrition.MAX_LOG_KCAL;
        double input = read(field, label + "（" + ENERGY_UNITS[unit] + "）", 0, energyInUnit(maxKcal, unit));
        return unit == 0 ? Nutrition.kjToKcal(input) : input;
    }

    private static double energyInUnit(double kcal, int unit) {
        return unit == 0 ? Nutrition.kcalToKj(kcal) : kcal;
    }

    private static String inputAmount(double amount, int maxLength) {
        BigDecimal number = BigDecimal.valueOf(amount);
        int wholeDigits = Math.max(0, number.precision() - number.scale());
        String text = number.setScale(maxLength - wholeDigits - 1, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
        return text.length() > maxLength && text.startsWith("0.") ? text.substring(1) : text;
    }

    private static Double[] macroInputs(EditText[] macros) {
        Double[] provided = new Double[macros.length];
        for (int i = 0; i < macros.length; i++) {
            if (!value(macros[i]).isEmpty()) {
                provided[i] = read(macros[i], Nutrition.NAMES[i], 0, Nutrition.MAX_LOG_MACRO);
            }
        }
        return provided;
    }


    private void saveEntry(String name, Nutrition.Amount amount,
                           int estimated, String foodId, double serving, int unit, Journal.Packaging packaging) {
        long id = editing == null ? 0 : editing.id;
        journal.save(day, new Journal.Entry(id, name, amount, estimated, foodId, serving, unit, packaging));
        navigate(DIARY);
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
    }

    private void statistics() {
        title("统计", "");
        LocalDate today = LocalDate.now();
        List<Journal.DailyIntake> days = journal.dailyIntake(today);
        double total = 0;
        for (Journal.DailyIntake entry : days) total += entry.amount.kcal;
        LinearLayout summary = ui.card(PALE, 15);
        summary.addView(ui.text("累计热量", 18, INK, true));
        ui.gap(summary, 7);
        String period = days.isEmpty() ? "暂无饮食记录"
                : days.get(days.size() - 1).day + " 至 " + days.get(0).day + " · " + days.size() + " 个记录日";
        summary.addView(ui.text(period, 12, MUTED, false));
        ui.gap(summary, 8);
        summary.addView(ui.text("累计摄入 " + rounded(total) + " 千卡", 16, INK, true));
        if (goal != null) {
            double targetTotal = goal.daily.kcal * days.size();
            ui.gap(summary, 5);
            summary.addView(ui.text("累计目标 " + rounded(targetTotal) + " 千卡", 13, MUTED, false));
            ui.gap(summary, 5);
            summary.addView(ui.text("累计差值 " + signedKcal(total - targetTotal), 16, GREEN, true));
            ui.gap(summary, 6);
            summary.addView(ui.text("差值为摄入减去目标，按当前每日目标和截至今天的记录日计算。", 12, MUTED, false));
        } else {
            ui.gap(summary, 6);
            summary.addView(ui.text("设置每日目标后可查看进度和热量差值。", 12, MUTED, false));
        }
        ui.gap(summary, 12);
        summary.addView(ui.button(goal == null ? "设置每日目标" : "编辑每日目标", false, v -> openGoalSettings()));
        body.addView(summary);
        ui.gap(body, 17);
        body.addView(ui.text("每日进度", 22, INK, true));
        ui.gap(body, 8);
        if (days.isEmpty() || !days.get(0).day.equals(today)) {
            body.addView(ui.text("今天尚无饮食记录。", 13, MUTED, false));
            ui.gap(body, 8);
        }
        if (!days.isEmpty()) {
            LinearLayout card = ui.card(WHITE, 14);
            body.addView(card);
            showDailyProgress(card, days, 0);
        }
    }

    private void showDailyProgress(LinearLayout card, List<Journal.DailyIntake> days, int page) {
        card.removeAllViews();
        int first = page * FOOD_PAGE_SIZE;
        int end = Math.min(first + FOOD_PAGE_SIZE, days.size());
        for (Journal.DailyIntake entry : days.subList(first, end)) {
            if (card.getChildCount() > 0) ui.line(card);
            LinearLayout row = ui.column();
            row.setPadding(0, ui.dp(8), 0, ui.dp(8));
            LinearLayout heading = ui.row();
            ui.weight(heading, ui.text(entry.day.toString(), 15, INK, true));
            String calories = rounded(entry.amount.kcal) + " 千卡";
            if (goal == null) {
                heading.addView(ui.text(calories, 14, GREEN, true));
                row.addView(heading);
            } else {
                double target = goal.daily.kcal;
                double progress = entry.amount.kcal / target;
                heading.addView(ui.text(rounded(progress * 100) + "%", 15, GREEN, true));
                row.addView(heading);
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(1000);
                bar.setProgress((int) Math.round(Math.min(1, progress) * bar.getMax()));
                bar.setProgressTintList(ColorStateList.valueOf(progress > 1 ? ERROR : GREEN));
                bar.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
                bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.addView(bar, new LinearLayout.LayoutParams(-1, ui.dp(8)));
                ui.gap(row, 4);
                row.addView(ui.text("摄入 " + calories + " / 目标 " + rounded(target)
                        + " 千卡 · 差值 " + signedKcal(entry.amount.kcal - target), 13, MUTED, false));
                ui.gap(row, 4);
                row.addView(ui.text("蛋白质 " + rounded(entry.amount.grams[0] / goal.daily.grams[0] * 100)
                        + "% · 脂肪 " + rounded(entry.amount.grams[1] / goal.daily.grams[1] * 100)
                        + "% · 碳水 " + rounded(entry.amount.grams[2] / goal.daily.grams[2] * 100)
                        + "%", 12, MUTED, false));
            }
            card.addView(row);
        }
        if (days.size() > FOOD_PAGE_SIZE) {
            addPagination(card, page, days.size(), next -> showDailyProgress(card, days, next));
        }
    }

    private static String signedKcal(double difference) {
        String amount = rounded(Math.abs(difference));
        String sign = amount.equals("0") ? "" : difference < 0 ? "−" : "+";
        return sign + amount + " 千卡";
    }

    private void openGoalSettings() {
        hideKeyboard();
        goalSettingsOpen = true;
        openDetailPage("每日目标", "根据体重目标估算每日热量和三大营养素。", goalForm());
    }

    private LinearLayout goalForm() {
        LinearLayout form = ui.column();
        if (goal != null) {
            LinearLayout plan = ui.card(PALE, 15);
            plan.addView(ui.text("当前每日目标", 13, GREEN, true));
            ui.gap(plan, 7);
            plan.addView(ui.text(amountSummary(goal.daily), 16, GREEN, true));
            ui.gap(plan, 6);
            plan.addView(ui.text("估算维持热量 " + rounded(goal.maintenance) + " 千卡 / 天", 12, MUTED, false));
            form.addView(plan);
            ui.gap(form, 13);
        }

        LinearLayout card = ui.card(WHITE, 14);
        card.addView(ui.text("身体资料", 18, INK, true));
        ui.gap(card, 12);
        LinearLayout first = ui.row();
        LinearLayout heightField = ui.column();
        LinearLayout weightField = ui.column();
        EditText height = labeledInput(heightField, "身高（厘米）", "170",
                profile.getString("height", ""), NUMBER, 7);
        EditText weight = labeledInput(weightField, "当前体重（公斤）", "70",
                profile.getString("weight", ""), NUMBER, 7);
        ui.weight(first, heightField);
        ui.space(first, 7);
        ui.weight(first, weightField);
        card.addView(first);
        ui.gap(card, 10);

        LinearLayout second = ui.row();
        LinearLayout ageField = ui.column();
        LinearLayout sexField = ui.column();
        EditText age = labeledInput(ageField, "年龄（岁）", "30", profile.getString("age", ""),
                InputType.TYPE_CLASS_NUMBER, 3);
        sexField.addView(ui.text("生理性别", 13, MUTED, true));
        ui.gap(sexField, 5);
        Spinner sex = spinner("生理性别", SEX, profile.getInt("sex", 0));
        sexField.addView(sex);
        ui.weight(second, ageField);
        ui.space(second, 7);
        ui.weight(second, sexField);
        card.addView(second);
        ui.gap(card, 10);
        card.addView(ui.text("日常活动量", 13, MUTED, true));
        ui.gap(card, 5);
        Spinner activity = spinner("日常活动量", ACTIVITY, profile.getInt("activity", 0));
        card.addView(activity);
        form.addView(card);
        ui.gap(form, 12);

        LinearLayout targetCard = ui.card(WHITE, 14);
        targetCard.addView(ui.text("体重目标", 18, INK, true));
        ui.gap(targetCard, 12);
        LinearLayout targets = ui.row();
        LinearLayout targetField = ui.column();
        LinearLayout paceField = ui.column();
        EditText target = labeledInput(targetField, "目标体重（公斤）", "65",
                profile.getString("target", ""), NUMBER, 7);
        EditText pace = labeledInput(paceField, "每周减重（公斤）", "0.25",
                profile.getString("pace", ""), NUMBER, 7);
        ui.weight(targets, targetField);
        ui.space(targets, 7);
        ui.weight(targets, paceField);
        targetCard.addView(targets);
        ui.gap(targetCard, 8);
        targetCard.addView(ui.text("目标体重和当前体重相同时，按维持体重计算。", 12, MUTED, false));
        TextView error = errorText(targetCard);
        form.addView(targetCard);
        ui.gap(form, 12);
        form.addView(ui.button("计算并保存目标", true, v -> {
            try {
                double heightCm = read(height, "身高", 100, 260);
                double weightKg = read(weight, "当前体重", 30, 500);
                double targetKg = read(target, "目标体重", 30, 500);
                double weekly = read(pace, "每周减重", 0, 1);
                double enteredAge = read(age, "年龄", 18, 120);
                int years = (int) enteredAge;
                if (years != enteredAge) throw new IllegalArgumentException("年龄应填写整数。");
                int biologicalSex = sex.getSelectedItemPosition();
                if (biologicalSex == 0) throw new IllegalArgumentException("请选择生理性别。");
                int intensity = activity.getSelectedItemPosition();
                Nutrition.Goal result = Nutrition.goal(heightCm, weightKg, targetKg, weekly,
                        years, biologicalSex == 2, intensity);
                boolean saved = profile.edit().putString("height", value(height)).putString("weight", value(weight))
                        .putString("target", value(target)).putString("pace", value(pace)).putString("age", Integer.toString(years))
                        .putInt("sex", biologicalSex).putInt("activity", intensity).commit();
                if (!saved) throw new IllegalArgumentException("目标保存失败，请重试。");
                goal = result;
                navigate(tab);
                Toast.makeText(this, "每日目标已更新", Toast.LENGTH_SHORT).show();
            } catch (IllegalArgumentException validation) {
                showError(error, validation.getMessage());
            }
        }));
        ui.gap(form, 9);
        form.addView(ui.button("计算方式与食物数据", false, v -> new AlertDialog.Builder(this)
                .setTitle("计算方式与食物数据")
                .setMessage("热量目标使用成人 Mifflin–St Jeor 静息代谢估算，乘以活动系数后扣除减重所需热量。"
                        + "蛋白质、脂肪、碳水化合物分别按 25%、30%、45% 的目标热量换算。"
                        + "\n\n体重变化与热量消耗是估算值。计算面向成人，孕期和哺乳期请使用专业指导。"
                        + "\n\n离线食物库包含 " + catalog.size() + " 项美国农业部 USDA FoodData Central SR Legacy 食物。"
                        + "包装标签或实际配方可能与库中数据有差异。")
                .setPositiveButton("关闭", null).show()));
        return form;
    }

    private Nutrition.Goal restoreGoal() {
        if (!profile.contains("height")) return null;
        try {
            return Nutrition.goal(
                    Double.parseDouble(profile.getString("height", "").replace(',', '.')),
                    Double.parseDouble(profile.getString("weight", "").replace(',', '.')),
                    Double.parseDouble(profile.getString("target", "").replace(',', '.')),
                    Double.parseDouble(profile.getString("pace", "").replace(',', '.')),
                    Integer.parseInt(profile.getString("age", "")),
                    profile.getInt("sex", 0) == 2, profile.getInt("activity", 0));
        } catch (IllegalArgumentException invalidProfile) {
            return null;
        }
    }

    private Spinner spinner(String label, String[] options, int selected) {
        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        spinner.setContentDescription(label);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, options) {
            @Override public View getView(int position, View reusable, android.view.ViewGroup parent) {
                TextView content = (TextView) super.getView(position, reusable, parent);
                content.setTextColor(INK);
                content.setTextSize(15);
                content.setPadding(ui.dp(9), 0, 0, 0);
                return content;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setMinimumHeight(ui.dp(48));
        return spinner;
    }

    private EditText labeledInput(LinearLayout section, String label, String hint, String initial, int type, int max) {
        return labeledInput(section, ui.text(label, 12, MUTED, true), hint, initial, type, max);
    }

    private EditText labeledInput(LinearLayout section, TextView caption, String hint, String initial, int type, int max) {
        EditText input = ui.input(caption.getText().toString(), hint, initial, type, max);
        input.setId(View.generateViewId());
        caption.setLabelFor(input.getId());
        section.addView(caption);
        ui.gap(section, 5);
        section.addView(input);
        return input;
    }

    private TextView errorText(LinearLayout section) {
        TextView error = ui.text("", 13, ERROR, true);
        error.setVisibility(View.GONE);
        error.setPadding(0, ui.dp(7), 0, 0);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        section.addView(error);
        return error;
    }

    private static void showError(TextView error, String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        error.announceForAccessibility(message);
    }

    private static void watch(EditText input, Runnable action) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                action.run();
            }
        });
    }

    private void hideKeyboard() {
        if (getCurrentFocus() == null) return;
        InputMethodManager input = getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
    }

    private static String value(EditText edit) {
        return edit.getText().toString().trim();
    }

    private static double read(EditText edit, String label, double min, double max) {
        String field = value(edit).replace(',', '.');
        if (field.isEmpty()) throw new IllegalArgumentException("请填写" + label + "。");
        try {
            double value = Double.parseDouble(field);
            if (Double.isFinite(value) && value >= min && value <= max) return value;
        } catch (NumberFormatException invalidNumber) {
            throw new IllegalArgumentException(label + "需要填写数字。");
        }
        throw new IllegalArgumentException(label + "应在 " + inputNumber(min) + " 至 " + inputNumber(max) + " 之间。");
    }

    private static String amountSummary(Nutrition.Amount amount) {
        return rounded(amount.kcal) + " 千卡\n" + macroSummary(amount);
    }

    private static String macroSummary(Nutrition.Amount amount) {
        return "蛋白质 " + decimal(amount.grams[0])
                + " 克  ·  脂肪 " + decimal(amount.grams[1]) + " 克  ·  碳水 " + decimal(amount.grams[2]) + " 克";
    }

    private static String rounded(double amount) {
        return displayNumber(amount, "%,.0f");
    }

    private static String decimal(double amount) {
        return displayNumber(amount, "%,.1f");
    }

    private static String displayNumber(double amount, String format) {
        // Drop floating-point noise before rounding totals such as 15.75 grams.
        return String.format(Locale.US, format, BigDecimal.valueOf(amount).round(DISPLAY_PRECISION));
    }

    private static String inputNumber(double amount) {
        return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }
}
