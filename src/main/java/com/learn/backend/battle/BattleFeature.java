package com.learn.backend.battle;

import com.learn.backend.exception.ServiceUnavailableException;

/** Whether Battle Mode can run (Firebase configured), plus the Firebase custom-token minter when available. */
public class BattleFeature {

    @FunctionalInterface
    public interface TokenMinter {
        String mint(String uid) throws Exception;
    }

    private final boolean enabled;
    private final TokenMinter tokenMinter;

    public BattleFeature(boolean enabled, TokenMinter tokenMinter) {
        this.enabled = enabled;
        this.tokenMinter = tokenMinter;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void requireEnabled() {
        if (!enabled) {
            throw new ServiceUnavailableException("Battles are not configured");
        }
    }

    public TokenMinter requireTokenMinter() {
        requireEnabled();
        if (tokenMinter == null) {
            throw new ServiceUnavailableException(
                    "Firebase sign-in tokens are unavailable (battles.fake-rtdb is on; local testing only)");
        }
        return tokenMinter;
    }
}
