package com.learn.backend.dto.response;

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
public class FirebaseTokenResponse {

    /** Firebase custom token; sign in with signInWithCustomToken. Its uid is the backend user id. */
    private String token;
    /** Server epoch ms, so the client can compute its clock offset for phaseEndsAt countdowns. */
    private long serverTime;
}
