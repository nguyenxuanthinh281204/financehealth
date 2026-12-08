package com.financehealth.note;

import com.financehealth.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Ghi/xóa file ảnh của ghi chú ở kho lưu trữ, khớp với giao dịch DB:
 * file mới bị xóa lại nếu giao dịch hỏng; file cũ chỉ xóa sau khi giao dịch xóa dòng đã commit.
 */
@Component
class NoteImageStore {

    private static final Logger log = LoggerFactory.getLogger(NoteImageStore.class);

    private final StorageService storage;

    NoteImageStore(StorageService storage) {
        this.storage = storage;
    }

    String newKey(long userId, String ext) {
        return "notes/" + userId + "/" + UUID.randomUUID() + ext;
    }

    void put(String key, byte[] bytes, String contentType) {
        try {
            storage.put(key, new ByteArrayInputStream(bytes), bytes.length, contentType);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        removeOnRollback(List.of(key));
    }

    void copy(String from, String to) {
        storage.copy(from, to);
        removeOnRollback(List.of(to));
    }

    String url(String key) {
        return storage.signedUrl(key);
    }

    /** Xóa file sau khi giao dịch hiện tại commit (không có giao dịch thì xóa ngay). */
    void deleteAfterCommit(Collection<String> keys) {
        if (keys.isEmpty()) return;
        List<String> copy = List.copyOf(keys);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteQuietly(copy);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(copy);
            }
        });
    }

    private void removeOnRollback(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) deleteQuietly(keys);
            }
        });
    }

    private void deleteQuietly(List<String> keys) {
        for (String k : keys) {
            try {
                storage.delete(k);
            } catch (RuntimeException e) {
                // File mồ côi không ảnh hưởng người dùng; ghi log để dọn tay nếu cần
                log.warn("Không xóa được file ảnh ghi chú {}: {}", k, e.getMessage());
            }
        }
    }
}
