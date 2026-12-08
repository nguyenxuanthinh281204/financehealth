package com.financehealth.note;

import com.financehealth.common.ApiException;
import com.financehealth.note.NoteDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class NoteService {

    static final String DEFAULT_COLOR = "default";
    static final Set<String> COLORS = Set.of(DEFAULT_COLOR, "red", "orange", "yellow", "green", "teal", "blue",
            "darkblue", "purple", "pink", "brown", "gray");
    static final Duration TRASH_TTL = Duration.ofDays(7);
    static final int MAX_LABELS = 50;
    static final int MAX_IMAGES = 20;
    static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    static final Map<String, String> IMAGE_TYPES = Map.of(
            "image/jpeg", ".jpg", "image/png", ".png", "image/webp", ".webp", "image/gif", ".gif");

    private final NoteRepository notes;
    private final NoteLabelRepository labels;
    private final NoteImageRepository images;
    private final NoteImageStore store;

    public NoteService(NoteRepository notes, NoteLabelRepository labels, NoteImageRepository images, NoteImageStore store) {
        this.notes = notes;
        this.labels = labels;
        this.images = images;
        this.store = store;
    }

    /** Lấy tất cả; đồng thời xóa hẳn ghi chú (kèm file ảnh) nằm trong thùng rác quá 7 ngày. */
    @Transactional
    public NotesBoard board(long userId) {
        Instant before = Instant.now().minus(TRASH_TTL);
        store.deleteAfterCommit(images.keysOfTrashedBefore(userId, before));
        notes.purgeTrashed(userId, before);
        return snapshot(userId);
    }

    @Transactional
    public NoteView create(long userId, CreateNoteRequest req) {
        Note note = new Note(userId, notes.minPosition(userId) - 1);
        note.setTitle(strip(req.title()));
        note.setBody(trimEnd(req.body()));
        note.setChecklist(Boolean.TRUE.equals(req.checklist()));
        note.setItems(toItems(req.items()));
        note.setColor(color(req.color()));
        note.setArchived(Boolean.TRUE.equals(req.archived()));
        // Ghi chú lưu trữ không ghim được (giống Keep)
        note.setPinned(Boolean.TRUE.equals(req.pinned()) && !note.isArchived());
        boolean withImages = Boolean.TRUE.equals(req.withImages());
        if (isEmpty(note) && !withImages && (req.labelIds() == null || req.labelIds().isEmpty())) {
            throw ApiException.badRequest("Ghi chú trống");
        }
        notes.saveAndFlush(note);
        if (req.labelIds() != null) setLabels(userId, note, req.labelIds());
        return view(note);
    }

    @Transactional
    public NoteView update(long userId, long id, UpdateNoteRequest req) {
        Note note = find(userId, id);
        boolean trashedBefore = note.isTrashed();
        if (req.trashed() != null) note.setTrashed(req.trashed());
        // Trong thùng rác chỉ được khôi phục, không sửa nội dung
        if (trashedBefore && note.isTrashed()) throw ApiException.badRequest("Không sửa được ghi chú trong thùng rác");
        if (req.title() != null) note.setTitle(strip(req.title()));
        if (req.body() != null) note.setBody(trimEnd(req.body()));
        if (req.checklist() != null) note.setChecklist(req.checklist());
        if (req.items() != null) note.setItems(toItems(req.items()));
        if (req.color() != null) note.setColor(color(req.color()));
        if (req.archived() != null) {
            note.setArchived(req.archived());
            if (req.archived()) note.setPinned(false);
        }
        if (req.pinned() != null) {
            note.setPinned(req.pinned());
            // Ghim một ghi chú đang lưu trữ thì đưa nó ra ngoài
            if (req.pinned()) note.setArchived(false);
        }
        if (req.labelIds() != null) setLabels(userId, note, req.labelIds());
        // "Đã chỉnh sửa lúc..." chỉ tính khi đổi nội dung, không tính ghim/màu/lưu trữ
        if (req.title() != null || req.body() != null || req.checklist() != null || req.items() != null) note.touch();
        notes.flush();
        return view(note);
    }

    /** Tạo bản sao (Keep: "Tạo bản sao"), đặt ngay trên bản gốc ở đầu danh sách. */
    @Transactional
    public NoteView copy(long userId, long id) {
        Note src = find(userId, id);
        if (src.isTrashed()) throw ApiException.badRequest("Không sao chép được ghi chú trong thùng rác");
        Note note = new Note(userId, notes.minPosition(userId) - 1);
        note.setTitle(src.getTitle());
        note.setBody(src.getBody());
        note.setChecklist(src.isChecklist());
        note.setItems(src.getItems());
        note.setColor(src.getColor());
        note.setArchived(src.isArchived());
        notes.saveAndFlush(note);
        notes.labelIdsOf(src.getId()).forEach(l -> notes.addLabel(note.getId(), l));
        // Bản sao có file ảnh riêng, xóa bản này không làm mất ảnh của bản kia
        for (NoteImage img : images.findByNoteIdOrderByPositionAscIdAsc(src.getId())) {
            String key = store.newKey(userId, extOf(img.getStorageKey()));
            store.copy(img.getStorageKey(), key);
            images.save(new NoteImage(note.getId(), userId, key, img.getContentType(), img.getSizeBytes(),
                    img.getWidth(), img.getHeight(), img.getPosition()));
        }
        images.flush();
        return view(note);
    }

    /** Thêm một ảnh vào ghi chú (dán, chọn file, kéo thả); trả về ghi chú đã cập nhật. */
    @Transactional
    public NoteView addImage(long userId, long id, MultipartFile file, Integer width, Integer height) {
        Note note = find(userId, id);
        if (note.isTrashed()) throw ApiException.badRequest("Không sửa được ghi chú trong thùng rác");
        if (images.countByNoteId(id) >= MAX_IMAGES) throw ApiException.badRequest("Mỗi ghi chú tối đa " + MAX_IMAGES + " ảnh");
        String type = baseType(file.getContentType());
        String ext = IMAGE_TYPES.get(type);
        if (ext == null) throw ApiException.badRequest("Chỉ nhận ảnh JPG, PNG, WEBP hoặc GIF");
        if (file.isEmpty()) throw ApiException.badRequest("Ảnh trống");
        if (file.getSize() > MAX_IMAGE_BYTES) throw ApiException.badRequest("Ảnh tối đa 10 MB");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String key = store.newKey(userId, ext);
        store.put(key, bytes, type);
        images.saveAndFlush(new NoteImage(id, userId, key, type, bytes.length, dimension(width), dimension(height),
                images.maxPosition(id) + 1));
        note.touch();
        notes.flush();
        return view(note);
    }

    @Transactional
    public NoteView deleteImage(long userId, long id, long imageId) {
        Note note = find(userId, id);
        if (note.isTrashed()) throw ApiException.badRequest("Không sửa được ghi chú trong thùng rác");
        NoteImage img = images.findByIdAndNoteIdAndUserId(imageId, id, userId).orElseThrow(() -> ApiException.notFound("ảnh"));
        images.delete(img);
        images.flush();
        store.deleteAfterCommit(List.of(img.getStorageKey()));
        note.touch();
        notes.flush();
        return view(note);
    }

    /** Xóa vĩnh viễn; chỉ áp dụng cho ghi chú đã ở thùng rác. */
    @Transactional
    public void delete(long userId, long id) {
        Note note = find(userId, id);
        if (!note.isTrashed()) throw ApiException.badRequest("Chuyển ghi chú vào thùng rác trước");
        store.deleteAfterCommit(images.keysOfNote(note.getId()));
        notes.delete(note);
    }

    @Transactional
    public NotesBoard emptyTrash(long userId) {
        store.deleteAfterCommit(images.keysOfTrashed(userId));
        notes.emptyTrash(userId);
        return snapshot(userId);
    }

    @Transactional
    public NotesBoard createLabel(long userId, LabelRequest req) {
        String name = req.name().strip();
        if (labels.countByUserId(userId) >= MAX_LABELS) throw ApiException.badRequest("Tối đa " + MAX_LABELS + " nhãn");
        if (labels.existsByUserIdAndNameIgnoreCase(userId, name)) throw ApiException.badRequest("Nhãn này đã có");
        labels.save(new NoteLabel(userId, name));
        return snapshot(userId);
    }

    @Transactional
    public NotesBoard renameLabel(long userId, long id, LabelRequest req) {
        NoteLabel label = findLabel(userId, id);
        String name = req.name().strip();
        if (!label.getName().equalsIgnoreCase(name) && labels.existsByUserIdAndNameIgnoreCase(userId, name)) {
            throw ApiException.badRequest("Nhãn này đã có");
        }
        label.setName(name);
        return snapshot(userId);
    }

    /** Xóa nhãn, ghi chú vẫn giữ nguyên. */
    @Transactional
    public NotesBoard deleteLabel(long userId, long id) {
        labels.delete(findLabel(userId, id));
        return snapshot(userId);
    }

    private void setLabels(long userId, Note note, List<Long> labelIds) {
        Set<Long> wanted = new LinkedHashSet<>(labelIds);
        if (labels.findByUserIdAndIdIn(userId, wanted).size() != wanted.size()) throw ApiException.notFound("nhãn");
        notes.clearLabels(note.getId());
        wanted.forEach(l -> notes.addLabel(note.getId(), l));
    }

    private NotesBoard snapshot(long userId) {
        notes.flush();
        Map<Long, List<Long>> links = new HashMap<>();
        for (Object[] row : notes.labelLinks(userId)) {
            links.computeIfAbsent(((Number) row[0]).longValue(), k -> new ArrayList<>()).add(((Number) row[1]).longValue());
        }
        links.values().forEach(Collections::sort);
        List<LabelView> labelViews = labels.findByUserIdOrderByNameAsc(userId).stream()
                .map(l -> new LabelView(l.getId(), l.getName())).toList();
        // Ảnh của mọi ghi chú lấy bằng một truy vấn, tránh N+1
        Map<Long, List<ImageView>> imagesByNote = new HashMap<>();
        for (NoteImage img : images.findByUserIdOrderByNoteIdAscPositionAscIdAsc(userId)) {
            imagesByNote.computeIfAbsent(img.getNoteId(), k -> new ArrayList<>()).add(imageView(img));
        }
        List<NoteView> noteViews = notes.findByUserIdOrderByPositionAscIdDesc(userId).stream()
                .map(n -> view(n, links.getOrDefault(n.getId(), List.of()), imagesByNote.getOrDefault(n.getId(), List.of())))
                .toList();
        return new NotesBoard(labelViews, noteViews);
    }

    private NoteView view(Note n) {
        List<ImageView> imgs = images.findByNoteIdOrderByPositionAscIdAsc(n.getId()).stream().map(this::imageView).toList();
        return view(n, notes.labelIdsOf(n.getId()), imgs);
    }

    private ImageView imageView(NoteImage img) {
        return new ImageView(img.getId(), store.url(img.getStorageKey()), img.getWidth(), img.getHeight());
    }

    private static NoteView view(Note n, List<Long> labelIds, List<ImageView> imgs) {
        List<ItemDto> items = n.getItems().stream().map(i -> new ItemDto(i.id(), i.text(), i.checked())).toList();
        return new NoteView(n.getId(), n.getTitle(), n.getBody(), n.isChecklist(), items, n.getColor(), n.isPinned(),
                n.isArchived(), n.getTrashedAt(), n.getPosition(), labelIds, imgs, n.getCreatedAt(), n.getUpdatedAt());
    }

    /** Kích thước do máy khách gửi chỉ dùng để giữ chỗ hiển thị; giá trị lạ thì bỏ. */
    private static Integer dimension(Integer v) {
        return v == null || v < 1 || v > 20000 ? null : v;
    }

    private static String extOf(String key) {
        int dot = key.lastIndexOf('.');
        return dot >= 0 ? key.substring(dot) : "";
    }

    private static String baseType(String contentType) {
        if (contentType == null) return "";
        int semi = contentType.indexOf(';');
        return (semi >= 0 ? contentType.substring(0, semi) : contentType).trim().toLowerCase();
    }

    private Note find(long userId, long id) {
        return notes.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("ghi chú"));
    }

    private NoteLabel findLabel(long userId, long id) {
        return labels.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("nhãn"));
    }

    private static boolean isEmpty(Note n) {
        return n.getTitle().isEmpty() && n.getBody().isBlank()
                && n.getItems().stream().allMatch(i -> i.text().isBlank());
    }

    private static List<Note.Item> toItems(List<ItemDto> items) {
        if (items == null) return List.of();
        List<Note.Item> out = new ArrayList<>();
        for (ItemDto i : items) {
            String itemId = i.id() == null || i.id().isBlank() ? UUID.randomUUID().toString().substring(0, 8) : i.id();
            out.add(new Note.Item(itemId, i.text().strip(), i.checked()));
        }
        return out;
    }

    private static String color(String c) {
        if (c == null) return DEFAULT_COLOR;
        if (!COLORS.contains(c)) throw ApiException.badRequest("Màu không hợp lệ");
        return c;
    }

    private static String strip(String s) {
        return s == null ? "" : s.strip();
    }

    /** Giữ nguyên thụt đầu dòng, chỉ bỏ khoảng trắng thừa ở cuối. */
    private static String trimEnd(String s) {
        return s == null ? "" : s.stripTrailing();
    }
}
