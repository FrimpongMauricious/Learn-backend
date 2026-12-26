package com.learn.backend.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learn.backend.enums.BattleStatus;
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
public class BattleInfoResponse {

    private UUID battleId;
    private String joinCode;
    private BattleStatus status;
    private UUID hostId;
    /**
     * Host only; omitted for everyone else. With the deck id a player could list the deck's questions,
     * correct answers included, during the battle.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private UUID deckId;
    private String deckTitle;
    private int questionCount;
    private int secondsPerQuestion;
    private int playerCount;
}
