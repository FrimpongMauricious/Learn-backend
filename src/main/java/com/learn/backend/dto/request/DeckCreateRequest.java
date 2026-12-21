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

    @NotNull
    private UUID ownerId;
}
