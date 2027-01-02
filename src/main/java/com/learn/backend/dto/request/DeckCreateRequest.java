package com.learn.backend.dto.request;

import com.learn.backend.enums.Level;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;


@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DeckCreateRequest {

    @NotBlank
    private String title;

    @NotBlank
    private String subject;

    @NotNull
    private Level level;

    private String sourceFileRef;

    /** Optional: the parser's /parse JSON response, stored as a string. */
    private String parsedContent;

    /**
     * Optional for now: the generation ticket (kind UPLOAD) this deck was made with. It is marked CONSUMED.
     * Old app versions send none; that is allowed and logged.
     */
    private UUID ticketId;
}
