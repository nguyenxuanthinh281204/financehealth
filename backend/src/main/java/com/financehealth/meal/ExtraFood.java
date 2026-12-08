package com.financehealth.meal;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Một món đã ăn ngoài thực đơn tuần trong một ngày. */
@Entity
@Table(name = "extra_foods")
public class ExtraFood {

    public enum Meal { BREAKFAST, LUNCH, DINNER, SNACK }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "eaten_on", nullable = false)
    private LocalDate eatenOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Meal meal;

    @Column(nullable = false)
    private String name;

    private BigDecimal kcal;
    private BigDecimal protein;
    private BigDecimal carbs;
    private BigDecimal fat;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected ExtraFood() {}

    public ExtraFood(Long userId) {
        this.userId = userId;
    }

    public void update(LocalDate eatenOn, Meal meal, String name, BigDecimal kcal, BigDecimal protein,
                       BigDecimal carbs, BigDecimal fat) {
        this.eatenOn = eatenOn;
        this.meal = meal;
        this.name = name;
        this.kcal = kcal;
        this.protein = protein;
        this.carbs = carbs;
        this.fat = fat;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public LocalDate getEatenOn() { return eatenOn; }
    public Meal getMeal() { return meal; }
    public String getName() { return name; }
    public BigDecimal getKcal() { return kcal; }
    public BigDecimal getProtein() { return protein; }
    public BigDecimal getCarbs() { return carbs; }
    public BigDecimal getFat() { return fat; }
    public Instant getCreatedAt() { return createdAt; }
}
