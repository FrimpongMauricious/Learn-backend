package com.learn.backend.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class BulkQuestionRequest {

    @NotEmpty
    @Valid
    private List<QuestionRequest> questions;

    /**
     * PUT (replace) only, optional for now: the REGENERATE ticket for this deck, marked CONSUMED.
     * Ignored by POST /bulk.
     */
    private UUID ticketId;
}
