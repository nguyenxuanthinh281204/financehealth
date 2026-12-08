-- Ảnh đính kèm ghi chú (dán từ clipboard, chọn file, kéo thả). File nằm ở kho lưu trữ (local / S3 / R2).
CREATE TABLE note_images (
    id           BIGSERIAL PRIMARY KEY,
    note_id      BIGINT       NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
    user_id      BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_key  VARCHAR(300) NOT NULL,
    content_type VARCHAR(50)  NOT NULL,
    size_bytes   BIGINT       NOT NULL,
    -- Kích thước ảnh để giao diện giữ chỗ đúng tỉ lệ trước khi ảnh tải xong
    width        INT,
    height       INT,
    position     INT          NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_note_images_note ON note_images (note_id);
CREATE INDEX idx_note_images_user ON note_images (user_id);
