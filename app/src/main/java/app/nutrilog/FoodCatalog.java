package app.nutrilog;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class FoodCatalog {
    static final class Food {
        final String id;
        final String name;
        final String description;
        final Nutrition.Amount perHundred;
        private final String searchText;
        private final String[] searchFields;

        Food(String[] fields) {
            id = fields[0];
            description = fields[2];
            name = fields[1].isEmpty() ? description : fields[1];
            searchFields = (name + "\t" + description + "\t" + fields[3].replace('|', '\t')).split("\t");
            for (int i = 0; i < searchFields.length; i++) searchFields[i] = searchableText(searchFields[i]);
            searchText = String.join(" ", searchFields);
            perHundred = new Nutrition.Amount(Double.parseDouble(fields[4]), Double.parseDouble(fields[5]),
                    Double.parseDouble(fields[6]), Double.parseDouble(fields[7]));
        }

        private boolean hasExactSearchTerm(String query) {
            for (String field : searchFields) {
                if (field.equals(query)) return true;
            }
            return false;
        }

        private boolean containsAll(String[] terms) {
            for (String term : terms) {
                if (!searchText.contains(term)) return false;
            }
            return true;
        }

        private boolean matchesInOrder(String[] terms) {
            for (String term : terms) {
                if (searchText.contains(term)) continue;
                boolean matched = false;
                for (String field : searchFields) {
                    if (containsInOrder(field, term)) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) return false;
            }
            return true;
        }
    }

    private final List<Food> foods = new ArrayList<>();
    private final Map<String, Food> names = new HashMap<>();
    private final Map<String, Food> identifiers = new HashMap<>();
    final double[] averageShares = new double[3];

    FoodCatalog(Context context) throws IOException {
        int samples = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("foods.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split("\t", -1);
                Food food = new Food(fields);
                foods.add(food);
                identifiers.put(food.id, food);
                names.putIfAbsent(normalize(food.name), food);
                names.putIfAbsent(normalize(food.description), food);
                for (String alias : fields[3].split("\\|")) {
                    if (!alias.isEmpty()) names.putIfAbsent(normalize(alias), food);
                }
                if (!fields[8].equals("1")) continue;
                double[] shares = Nutrition.shares(food.perHundred);
                if (shares == null) continue;
                for (int i = 0; i < shares.length; i++) averageShares[i] += shares[i];
                samples++;
            }
        }
        if (samples == 0) throw new IOException("No food samples with macronutrient data");
        for (int i = 0; i < averageShares.length; i++) averageShares[i] /= samples;
    }

    int size() {
        return foods.size();
    }

    Food byId(String id) {
        return identifiers.get(id);
    }

    Food exact(String name) {
        return names.get(normalize(name));
    }

    List<Food> search(String query) {
        String normalized = searchableText(query);
        if (normalized.isEmpty()) return Collections.emptyList();
        ArrayList<Food> exactMatches = new ArrayList<>();
        ArrayList<Food> directMatches = new ArrayList<>();
        ArrayList<Food> fuzzyMatches = new ArrayList<>();
        String[] terms = normalized.split("\\s+");
        for (Food food : foods) {
            if (food.hasExactSearchTerm(normalized)) exactMatches.add(food);
            else if (food.containsAll(terms)) directMatches.add(food);
            else if (food.matchesInOrder(terms)) fuzzyMatches.add(food);
        }
        exactMatches.addAll(directMatches);
        exactMatches.addAll(fuzzyMatches);
        return exactMatches;
    }

    static boolean containsInOrder(String text, String query) {
        int position = 0;
        for (int offset = 0; offset < query.length();) {
            int character = query.codePointAt(offset);
            int match = text.indexOf(character, position);
            if (match < 0) return false;
            int width = Character.charCount(character);
            position = match + width;
            offset += width;
        }
        return true;
    }

    private static String searchableText(String value) {
        StringBuilder text = new StringBuilder(value.length());
        int depth = 0;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '(' || character == '（' || character == '[' || character == '［' || character == '【') {
                if (depth++ == 0) text.append(' ');
            } else if (character == ')' || character == '）' || character == ']' || character == '］' || character == '】') {
                if (depth > 0) depth--;
            } else if (depth == 0) {
                text.append(character);
            }
        }
        return normalize(text.toString());
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
