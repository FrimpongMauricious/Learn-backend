package com.learn.backend.dto.request;

import com.learn.backend.enums.TicketKind;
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
public class TicketRequest {

    @NotNull
    private TicketKind kind;

    /** Required for REGENERATE (the caller must own the deck); ignored for UPLOAD. */
    private UUID deckId;
}
