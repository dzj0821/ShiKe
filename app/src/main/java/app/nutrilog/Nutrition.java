package app.nutrilog;

final class Nutrition {
    static final int[] ENERGY_PER_GRAM = {4, 9, 4};
    static final String[] NAMES = {"蛋白质", "脂肪", "碳水化合物"};
    static final int MAX_LOG_KCAL = 50000;
    static final int MAX_LOG_MACRO = 12500;
    static final double DEFAULT_LABEL_GRAMS = 100;
    private static final double[] ACTIVITY_FACTORS = {1.2, 1.375, 1.55, 1.725};
    private static final double KJ_PER_KCAL = 4.184;

    static double kjToKcal(double amount) {
        return amount / KJ_PER_KCAL;
    }

    static double kcalToKj(double amount) {
        return amount * KJ_PER_KCAL;
    }

    static final class Amount {
        final double kcal;
        final double[] grams;

        Amount(double kcal, double protein, double fat, double carbs) {
            this.kcal = kcal;
            grams = new double[]{protein, fat, carbs};
        }

        Amount scale(double factor) {
            return new Amount(kcal * factor, grams[0] * factor, grams[1] * factor, grams[2] * factor);
        }

        Amount plus(Amount other) {
            return new Amount(kcal + other.kcal, grams[0] + other.grams[0],
                    grams[1] + other.grams[1], grams[2] + other.grams[2]);
        }
    }

    static final class Goal {
        final int maintenance;
        final Amount daily;

        Goal(int maintenance, Amount daily) {
            this.maintenance = maintenance;
            this.daily = daily;
        }
    }

    static Goal goal(double height, double weight, double target, double weekly, int age,
                     boolean male, int activity) {
        if (target > weight) throw new IllegalArgumentException("目标体重应小于或等于当前体重。");
        if (target < weight && weekly == 0) {
            throw new IllegalArgumentException("减重目标需要填写大于 0 的每周减重速度。");
        }
        double meters = height / 100;
        if (target < weight && target / (meters * meters) < 18.5) {
            throw new IllegalArgumentException("目标体重低于成人 BMI 18.5 对应的体重。请调整目标。");
        }
        double resting = 10 * weight + 6.25 * height - 5 * age + (male ? 5 : -161);
        double maintenance = resting * ACTIVITY_FACTORS[activity];
        double dailyDeficit = Math.min(weekly, weight - target) * 7700 / 7;
        double kcal = Math.round(maintenance - dailyDeficit);
        if (kcal < 1000) {
            throw new IllegalArgumentException("估算目标低于 1,000 千卡。请降低每周减重速度或核对资料。");
        }
        return new Goal((int) Math.round(maintenance),
                new Amount(kcal, kcal * 0.25 / 4, kcal * 0.30 / 9, kcal * 0.45 / 4));
    }

    static final class Estimate {
        final Amount amount;
        final int estimatedMask;

        Estimate(Amount amount, int estimatedMask) {
            this.amount = amount;
            this.estimatedMask = estimatedMask;
        }
    }

    static final class QuickAmount {
        final double kcal;
        final Double[] grams;

        QuickAmount(double kcal, Double[] grams) {
            this.kcal = kcal;
            this.grams = grams;
        }

        QuickAmount forPortion(double weightGrams) {
            return forPortion(weightGrams, DEFAULT_LABEL_GRAMS);
        }

        QuickAmount forPortion(double weightGrams, double basisGrams) {
            if (!Double.isFinite(basisGrams) || basisGrams <= 0) {
                throw new IllegalArgumentException("标签克重应大于 0。");
            }
            if (!Double.isFinite(weightGrams) || weightGrams <= 0) {
                throw new IllegalArgumentException("食用重量应大于 0。");
            }
            double factor = weightGrams / basisGrams;
            double actualKcal = kcal * factor;
            if (actualKcal > MAX_LOG_KCAL) {
                throw new IllegalArgumentException("换算后的热量超过 50,000 千卡，请核对包装数据和食用重量。");
            }
            Double[] actualGrams = new Double[grams.length];
            for (int i = 0; i < grams.length; i++) {
                if (grams[i] == null) continue;
                double amount = grams[i] * factor;
                if (amount > MAX_LOG_MACRO) {
                    throw new IllegalArgumentException("换算后的" + NAMES[i] + "超过 12,500 克，请核对输入。");
                }
                actualGrams[i] = amount;
            }
            return new QuickAmount(actualKcal, actualGrams);
        }
    }

    static Estimate estimate(double kcal, Double[] entered, double[] shares) {
        double assignedEnergy = 0;
        double missingShare = 0;
        int mask = 0;
        for (int i = 0; i < entered.length; i++) {
            if (entered[i] == null) {
                mask |= 1 << i;
                missingShare += shares[i];
            } else {
                assignedEnergy += entered[i] * ENERGY_PER_GRAM[i];
            }
        }
        double remaining = Math.max(0, kcal - assignedEnergy);
        double[] grams = new double[3];
        for (int i = 0; i < grams.length; i++) {
            if (entered[i] != null) {
                grams[i] = entered[i];
            } else if (missingShare > 0) {
                grams[i] = remaining * shares[i] / missingShare / ENERGY_PER_GRAM[i];
            } else {
                grams[i] = remaining / Integer.bitCount(mask) / ENERGY_PER_GRAM[i];
            }
        }
        return new Estimate(new Amount(kcal, grams[0], grams[1], grams[2]), mask);
    }

    static double[] shares(Amount amount) {
        double[] energy = new double[3];
        double sum = 0;
        for (int i = 0; i < energy.length; i++) {
            energy[i] = amount.grams[i] * ENERGY_PER_GRAM[i];
            sum += energy[i];
        }
        if (sum == 0) return null;
        for (int i = 0; i < energy.length; i++) energy[i] /= sum;
        return energy;
    }
}
