package com.learn.backend.service;

import com.learn.backend.dto.request.DeckCreateRequest;
import com.learn.backend.dto.request.DeckRenameRequest;
import com.learn.backend.dto.response.DeckResponse;
import com.learn.backend.dto.response.ParsedContentResponse;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.GenerationTicket;
import com.learn.backend.entity.User;
import com.learn.backend.enums.BattleStatus;
import com.learn.backend.enums.TicketKind;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.exception.ForbiddenException;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.DeckQuestionCount;
import com.learn.backend.repository.DeckRepository;
import com.learn.backend.repository.DeckSummary;
import com.learn.backend.repository.QuestionRepository;
import com.learn.backend.repository.QuizAttemptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DeckService {

    private final DeckRepository deckRepository;
    private final UserService userService;
    private final QuestionRepository questionRepository;
    private final QuizAttemptRepository quizAttemptRepository;
    private final BattleRepository battleRepository;
    private final BattleParticipantRepository battleParticipantRepository;
    private final GenerationTicketService ticketService;

    /** Consumes the request's UPLOAD ticket, if any, in the same transaction (see GenerationTicketService). */
    @Transactional
    public DeckResponse create(DeckCreateRequest request, UUID ownerId) {
        User owner = userService.getEntityById(ownerId);
        GenerationTicket ticket = ticketService.consumeIfPresent(ownerId, request.getTicketId(), TicketKind.UPLOAD,
                null, "POST /api/decks");

        Deck deck = Deck.builder()
                .owner(owner)
                .title(request.getTitle())
                .subject(request.getSubject())
                .level(request.getLevel())
                .sourceFileRef(request.getSourceFileRef())
                .parsedContent(request.getParsedContent())
                .build();

        Deck saved = deckRepository.save(deck);
        if (ticket != null) {
            ticket.setDeckId(saved.getId());
        }
        return toResponse(saved, 0);
    }

    /** Owner only. Two queries: the deck summary (without parsedContent) and its question count. */
    @Transactional(readOnly = true)
    public DeckResponse getById(UUID id, UUID userId) {
        DeckSummary summary = deckRepository.findSummaryById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Deck not found: " + id));
        requireOwner(id, summary.ownerId(), userId);
        return toResponse(summary, questionRepository.countByDeckId(id));
    }

    /**
     * Newest first. Exactly two queries regardless of deck count: one for the summaries (without
     * parsedContent) and one grouped count of questions per deck.
     */
    @Transactional(readOnly = true)
    public List<DeckResponse> getMine(UUID ownerId) {
        List<DeckSummary> summaries = deckRepository.findSummariesByOwnerId(ownerId);
        if (summaries.isEmpty()) {
            return List.of();
        }
        Map<UUID, Long> counts = questionRepository.countByDeckOwnerId(ownerId).stream()
                .collect(Collectors.toMap(DeckQuestionCount::deckId, DeckQuestionCount::questionCount));
        return summaries.stream()
                .map(s -> toResponse(s, counts.getOrDefault(s.id(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ParsedContentResponse getParsedContent(UUID deckId, UUID userId) {
        Deck deck = getOwnedEntity(deckId, userId);
        if (deck.getParsedContent() == null) {
            throw new ConflictException("Deck " + deckId
                    + " has no stored parsed content, so it cannot be regenerated. Re-upload the source file.");
        }
        return new ParsedContentResponse(deck.getParsedContent());
    }

    @Transactional
    public DeckResponse rename(UUID deckId, UUID userId, DeckRenameRequest request) {
        Deck deck = getOwnedEntity(deckId, userId);
        deck.setTitle(request.getTitle().trim());
        return toResponse(deck, questionRepository.countByDeckId(deckId));
    }

    /**
     * Deletes the deck and every row that references it, children first so no foreign key is violated:
     * battle participants -> battles -> quiz attempts -> questions -> deck.
     */
    @Transactional
    public void delete(UUID deckId, UUID userId) {
        Deck deck = getOwnedEntity(deckId, userId);
        if (battleRepository.existsByDeckIdAndStatusIn(deckId, List.of(BattleStatus.WAITING, BattleStatus.ACTIVE))) {
            throw new ConflictException("This deck is used by a battle that hasn't finished yet. "
                    + "Finish or leave that battle first (unstarted lobbies are cancelled after 30 minutes).");
        }
        battleParticipantRepository.deleteByBattleDeckId(deckId);
        battleRepository.deleteByDeckId(deckId);
        quizAttemptRepository.deleteByDeckId(deckId);
        questionRepository.deleteByDeckId(deckId);
        deckRepository.delete(deck);
    }

    Deck getEntityById(UUID id) {
        return deckRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Deck not found: " + id));
    }

    /**
     * Loads the deck (404 if missing) and checks that {@code userId} (the authenticated user) owns it
     * (403 otherwise).
     */
    Deck getOwnedEntity(UUID deckId, UUID userId) {
        Deck deck = getEntityById(deckId);
        requireOwner(deckId, deck.getOwner().getId(), userId);
        return deck;
    }

    /**
     * Same check as {@link #getOwnedEntity} (404, then 403) without loading the deck row: one query for the
     * owner id.
     */
    void checkOwner(UUID deckId, UUID userId) {
        UUID ownerId = deckRepository.findOwnerIdById(deckId)
                .orElseThrow(() -> new ResourceNotFoundException("Deck not found: " + deckId));
        requireOwner(deckId, ownerId, userId);
    }

    private static void requireOwner(UUID deckId, UUID ownerId, UUID userId) {
        if (!ownerId.equals(userId)) {
            throw new ForbiddenException("User " + userId + " does not own deck " + deckId);
        }
    }

    private DeckResponse toResponse(Deck deck, long questionCount) {
        return DeckResponse.builder()
                .id(deck.getId())
                .title(deck.getTitle())
                .subject(deck.getSubject())
                .level(deck.getLevel())
                .sourceFileRef(deck.getSourceFileRef())
                .ownerId(deck.getOwner().getId())
                .canRegenerate(deck.getParsedContent() != null)
                .questionCount(questionCount)
                .createdAt(deck.getCreatedAt())
                .build();
    }

    private DeckResponse toResponse(DeckSummary summary, long questionCount) {
        return DeckResponse.builder()
                .id(summary.id())
                .title(summary.title())
                .subject(summary.subject())
                .level(summary.level())
                .sourceFileRef(summary.sourceFileRef())
                .ownerId(summary.ownerId())
                .canRegenerate(summary.hasParsedContent())
                .questionCount(questionCount)
                .createdAt(summary.createdAt())
                .build();
    }
}
