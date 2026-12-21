package com.learn.backend.entity;

import com.learn.backend.enums.Level;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "decks")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Deck {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Level level;

    @Column(name = "source_file_ref")
    private String sourceFileRef;

    /**
     * Raw JSON (as a string) returned by the Python parser's /parse endpoint for this deck's slides.
     * Kept so questions can be regenerated later without re-uploading the file. Can be large, so it is
     * never included in {@code DeckResponse}; fetch it via GET /api/decks/{id}/parsed-content.
     */
    @Column(name = "parsed_content", columnDefinition = "TEXT")
    private String parsedContent;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}
