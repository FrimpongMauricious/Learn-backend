package com.learn.backend.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleSettingsRequest {

    @NotNull
    @Schema(description = "3-20 and at most the deck's question count", example = "5")
    private Integer questionCount;

    @NotNull
    @Schema(description = "10-30", example = "20")
    private Integer secondsPerQuestion;
}
