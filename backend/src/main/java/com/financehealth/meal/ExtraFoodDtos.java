package com.financehealth.meal;

import com.financehealth.meal.MealDtos.Macros;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ExtraFoodDtos {

    private ExtraFoodDtos() {}

    /** Dinh dưỡng tùy chọn; bỏ trống kcal mà có macro thì kcal = 4·đạm + 4·tinh bột + 9·béo. */
    public record ExtraFoodRequest(
            @NotNull LocalDate date,
            @NotNull ExtraFood.Meal meal,
            @NotBlank @Size(max = 120) String name,
            @DecimalMin("0") @DecimalMax("9999") BigDecimal kcal,
            @DecimalMin("0") @DecimalMax("999") BigDecimal protein,
            @DecimalMin("0") @DecimalMax("999") BigDecimal carbs,
            @DecimalMin("0") @DecimalMax("999") BigDecimal fat) {}

    public record ExtraFoodView(long id, LocalDate date, ExtraFood.Meal meal, String name,
                                BigDecimal kcal, BigDecimal protein, BigDecimal carbs, BigDecimal fat) {}

    /** total cộng các món đã có số, món bỏ trống tính 0 */
    public record ExtraDayView(LocalDate date, Macros total, List<ExtraFoodView> items) {}

    public record RecentView(String name, ExtraFood.Meal meal, BigDecimal kcal, BigDecimal protein,
                             BigDecimal carbs, BigDecimal fat) {}
}
