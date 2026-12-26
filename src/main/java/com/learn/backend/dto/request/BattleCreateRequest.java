package com.learn.backend.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleCreateRequest {

    @NotNull
    private UUID deckId;

    @Schema(description = "3-20, default 10. If the deck has fewer questions, all of them are used.", example = "10")
    private Integer questionCount;

    @Schema(description = "10-30, default 15", example = "15")
    private Integer secondsPerQuestion;
}
