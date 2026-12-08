package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.StoredFile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface StoredFileRepository extends JpaRepository<StoredFile, Long> {

    /**
     * Files nothing points to any more, older than {@code cutoff}: uploads that were never sent,
     * attachments of deleted messages and replaced avatars.
     */
    @Query("""
            SELECT f FROM StoredFile f
            WHERE f.createdAt < :cutoff
              AND NOT EXISTS (SELECT 1 FROM Message m WHERE m.attachment = f)
              AND NOT EXISTS (SELECT 1 FROM DirectMessage d WHERE d.attachment = f)
              AND NOT EXISTS (SELECT 1 FROM User u WHERE u.avatarFileId = f.id)
            ORDER BY f.id
            """)
    List<StoredFile> findUnreferencedBefore(@Param("cutoff") LocalDateTime cutoff, Pageable page);
}
