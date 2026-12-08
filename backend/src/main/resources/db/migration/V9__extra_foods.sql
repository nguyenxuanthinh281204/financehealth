-- Món đã ăn ngoài thực đơn tuần, nhập tay theo ngày. Dinh dưỡng là ước lượng, có thể bỏ trống.
CREATE TABLE extra_foods (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    eaten_on   DATE         NOT NULL,
    -- BREAKFAST, LUNCH, DINNER, SNACK (ăn vặt / ngoài bữa)
    meal       VARCHAR(10)  NOT NULL,
    name       VARCHAR(120) NOT NULL,
    kcal       NUMERIC(7, 1),
    protein    NUMERIC(6, 1),
    carbs      NUMERIC(6, 1),
    fat        NUMERIC(6, 1),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_extra_foods_user_date ON extra_foods (user_id, eaten_on);
