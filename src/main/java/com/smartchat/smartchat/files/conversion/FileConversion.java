package com.smartchat.smartchat.files.conversion;

import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One request to convert an uploaded file. The result is a new, unsent attachment: whichever of
 * the original and the result the user doesn't send is deleted by the usual cleanup job.
 */
@Entity
@Table(name = "file_conversions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileConversion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_file_id", nullable = false)
    private StoredFile sourceFile;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ConversionFormat targetFormat;

    private Integer maxDimension;

    @Enumerated(EnumType.STRING)
    private ConversionOptions.Quality quality;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "result_file_id")
    private StoredFile resultFile;

    /** Why it failed, in words the user can act on. */
    private String error;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime finishedAt;

    public ConversionOptions options() {
        return new ConversionOptions(maxDimension, quality);
    }

    public boolean isFinished() {
        return status == Status.DONE || status == Status.FAILED;
    }

    public enum Status {
        PENDING, RUNNING, DONE, FAILED
    }
}
