package com.smartchat.smartchat.files.conversion;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;

public interface FileConversionRepository extends JpaRepository<FileConversion, Long> {

    long countByOwner_IdAndStatusIn(Long ownerId, Collection<FileConversion.Status> statuses);

    /**
     * Jobs that never finished, e.g. because the instance running them was restarted. Without
     * this they'd spin forever in the user's composer.
     */
    @Modifying
    @Query("""
            UPDATE FileConversion c
            SET c.status = :failed, c.error = :error, c.finishedAt = :now
            WHERE c.status IN :statuses AND c.createdAt < :cutoff
            """)
    int failUnfinishedBefore(@Param("failed") FileConversion.Status failed,
                             @Param("statuses") Collection<FileConversion.Status> statuses,
                             @Param("cutoff") LocalDateTime cutoff,
                             @Param("error") String error,
                             @Param("now") LocalDateTime now);
}
