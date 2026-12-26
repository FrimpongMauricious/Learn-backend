package com.learn.backend.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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
public class BattleAnswerRequest {

    @NotNull
    @Min(0)
    @Schema(description = "Index of the current question (meta.currentIndex)", example = "0")
    private Integer questionIndex;

    @NotBlank
    @Schema(description = "The chosen option's exact text, as published in questions/{index}.options")
    private String option;
}
