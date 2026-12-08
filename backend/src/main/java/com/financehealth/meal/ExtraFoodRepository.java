package com.financehealth.meal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExtraFoodRepository extends JpaRepository<ExtraFood, Long> {

    List<ExtraFood> findByUserIdAndEatenOnOrderByCreatedAtAscIdAsc(Long userId, LocalDate eatenOn);

    List<ExtraFood> findByUserIdAndEatenOnBetween(Long userId, LocalDate from, LocalDate to);

    Optional<ExtraFood> findByIdAndUserId(Long id, Long userId);

    /** Các món đã nhập gần đây, mỗi tên (không phân biệt hoa thường) lấy lần nhập mới nhất. */
    @Query(value = """
            SELECT * FROM (
                SELECT DISTINCT ON (lower(name)) * FROM extra_foods
                 WHERE user_id = :userId
                 ORDER BY lower(name), created_at DESC, id DESC
            ) t ORDER BY created_at DESC, id DESC LIMIT :limit
            """, nativeQuery = true)
    List<ExtraFood> recent(long userId, int limit);
}
