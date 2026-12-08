package com.financehealth.note;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "note_images")
public class NoteImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "note_id", nullable = false)
    private Long noteId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    private Integer width;

    private Integer height;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected NoteImage() {}

    public NoteImage(Long noteId, Long userId, String storageKey, String contentType, long sizeBytes,
                     Integer width, Integer height, int position) {
        this.noteId = noteId;
        this.userId = userId;
        this.storageKey = storageKey;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.width = width;
        this.height = height;
        this.position = position;
    }

    public Long getId() { return id; }
    public Long getNoteId() { return noteId; }
    public Long getUserId() { return userId; }
    public String getStorageKey() { return storageKey; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public Integer getWidth() { return width; }
    public Integer getHeight() { return height; }
    public int getPosition() { return position; }
}
