package com.financehealth.meal;

import com.financehealth.common.ApiException;
import com.financehealth.meal.ExtraFoodDtos.*;
import com.financehealth.meal.MealDtos.Macros;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
public class ExtraFoodService {

    private final ExtraFoodRepository repo;

    public ExtraFoodService(ExtraFoodRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public ExtraDayView day(long userId, LocalDate date) {
        List<ExtraFood> items = repo.findByUserIdAndEatenOnOrderByCreatedAtAscIdAsc(userId, date);
        Macros total = Macros.ZERO;
        for (ExtraFood f : items) {
            total = total.plus(new Macros(orZero(f.getKcal()), orZero(f.getProtein()), orZero(f.getCarbs()), orZero(f.getFat())));
        }
        return new ExtraDayView(date, total, items.stream().map(ExtraFoodService::view).toList());
    }

    @Transactional(readOnly = true)
    public List<RecentView> recent(long userId) {
        return repo.recent(userId, 12).stream()
                .map(f -> new RecentView(f.getName(), f.getMeal(), f.getKcal(), f.getProtein(), f.getCarbs(), f.getFat()))
                .toList();
    }

    @Transactional
    public ExtraDayView create(long userId, ExtraFoodRequest req) {
        ExtraFood f = new ExtraFood(userId);
        apply(f, req);
        repo.save(f);
        return day(userId, req.date());
    }

    @Transactional
    public ExtraDayView update(long userId, long id, ExtraFoodRequest req) {
        ExtraFood f = find(userId, id);
        LocalDate before = f.getEatenOn();
        apply(f, req);
        repo.flush();
        // Đổi sang ngày khác thì trả về ngày đang xem (ngày cũ) để danh sách cập nhật đúng
        return day(userId, before);
    }

    @Transactional
    public ExtraDayView delete(long userId, long id) {
        ExtraFood f = find(userId, id);
        LocalDate date = f.getEatenOn();
        repo.delete(f);
        repo.flush();
        return day(userId, date);
    }

    private ExtraFood find(long userId, long id) {
        return repo.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("món ăn"));
    }

    private static void apply(ExtraFood f, ExtraFoodRequest req) {
        String name = req.name().trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) throw ApiException.badRequest("Nhập tên món");
        BigDecimal p = scale(req.protein()), c = scale(req.carbs()), fat = scale(req.fat());
        BigDecimal kcal = scale(req.kcal());
        if (kcal == null && (p != null || c != null || fat != null)) {
            kcal = orZero(p).multiply(BigDecimal.valueOf(4))
                    .add(orZero(c).multiply(BigDecimal.valueOf(4)))
                    .add(orZero(fat).multiply(BigDecimal.valueOf(9)))
                    .setScale(1, RoundingMode.HALF_UP);
        }
        f.update(req.date(), req.meal(), name, kcal, p, c, fat);
    }

    static ExtraFoodView view(ExtraFood f) {
        return new ExtraFoodView(f.getId(), f.getEatenOn(), f.getMeal(), f.getName(),
                f.getKcal(), f.getProtein(), f.getCarbs(), f.getFat());
    }

    private static BigDecimal scale(BigDecimal v) {
        return v == null ? null : v.setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal orZero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
