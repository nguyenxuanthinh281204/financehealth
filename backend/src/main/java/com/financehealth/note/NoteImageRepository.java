package com.financehealth.note;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NoteImageRepository extends JpaRepository<NoteImage, Long> {

    List<NoteImage> findByUserIdOrderByNoteIdAscPositionAscIdAsc(Long userId);

    List<NoteImage> findByNoteIdOrderByPositionAscIdAsc(Long noteId);

    Optional<NoteImage> findByIdAndNoteIdAndUserId(Long id, Long noteId, Long userId);

    long countByNoteId(Long noteId);

    @Query("select coalesce(max(i.position), -1) from NoteImage i where i.noteId = :noteId")
    int maxPosition(long noteId);

    /** Khóa file của ảnh thuộc các ghi chú sắp bị xóa hẳn (quá hạn thùng rác), để dọn kho sau khi xóa. */
    @Query(value = """
            SELECT i.storage_key FROM note_images i JOIN notes n ON n.id = i.note_id
            WHERE n.user_id = :userId AND n.trashed_at IS NOT NULL AND n.trashed_at < :before""", nativeQuery = true)
    List<String> keysOfTrashedBefore(long userId, Instant before);

    @Query(value = """
            SELECT i.storage_key FROM note_images i JOIN notes n ON n.id = i.note_id
            WHERE n.user_id = :userId AND n.trashed_at IS NOT NULL""", nativeQuery = true)
    List<String> keysOfTrashed(long userId);

    @Query("select i.storageKey from NoteImage i where i.noteId = :noteId")
    List<String> keysOfNote(long noteId);
}
