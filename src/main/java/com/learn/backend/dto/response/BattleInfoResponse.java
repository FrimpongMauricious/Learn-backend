package com.learn.backend.dto.response;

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
    private UUID deckId;
    private String deckTitle;
    private int questionCount;
    private int secondsPerQuestion;
    private int playerCount;
}
