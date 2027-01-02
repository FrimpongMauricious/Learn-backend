package com.learn.backend.enums;

/** ISSUED holds a slot; CONSUMED keeps it; RELEASED and EXPIRED give it back. */
public enum TicketStatus {
    ISSUED,
    CONSUMED,
    RELEASED,
    EXPIRED
}
