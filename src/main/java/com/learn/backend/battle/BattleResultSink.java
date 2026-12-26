package com.learn.backend.battle;

/** Where the engine hands a finished game for persistence (Postgres in the app, a recorder in tests). */
public interface BattleResultSink {

    void persistResults(LiveGame finishedGame);
}
