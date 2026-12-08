package com.financehealth.meal;

import com.financehealth.common.CurrentUser;
import com.financehealth.meal.ExtraFoodDtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Món đã ăn ngoài thực đơn tuần. */
@RestController
@RequestMapping("/api/extra-foods")
public class ExtraFoodController {

    private final ExtraFoodService service;

    public ExtraFoodController(ExtraFoodService service) {
        this.service = service;
    }

    @GetMapping
    public ExtraDayView day(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.day(CurrentUser.id(), date);
    }

    /** Món đã nhập gần đây để chọn nhanh. */
    @GetMapping("/recent")
    public List<RecentView> recent() {
        return service.recent(CurrentUser.id());
    }

    @PostMapping
    public ExtraDayView create(@Valid @RequestBody ExtraFoodRequest req) {
        return service.create(CurrentUser.id(), req);
    }

    @PutMapping("/{id}")
    public ExtraDayView update(@PathVariable long id, @Valid @RequestBody ExtraFoodRequest req) {
        return service.update(CurrentUser.id(), id, req);
    }

    @DeleteMapping("/{id}")
    public ExtraDayView delete(@PathVariable long id) {
        return service.delete(CurrentUser.id(), id);
    }
}
