package com.learn.backend.service;

import com.learn.backend.dto.request.DeckCreateRequest;
import com.learn.backend.dto.request.DeckRenameRequest;
import com.learn.backend.dto.response.DeckResponse;
import com.learn.backend.dto.response.ParsedContentResponse;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.User;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.exception.ForbiddenException;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.DeckRepository;
import com.learn.backend.repository.QuestionRepository;
import com.learn.backend.repository.QuizAttemptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DeckService {

    private final DeckRepository deckRepository;
    private final UserService userService;
    private final QuestionRepository questionRepository;
    private final QuizAttemptRepository quizAttemptRepository;
    private final BattleRepository battleRepository;
    private final BattleParticipantRepository battleParticipantRepository;

    @Transactional
    public DeckResponse create(DeckCreateRequest request) {
        User owner = userService.getEntityById(request.getOwnerId());

        Deck deck = Deck.builder()
                .owner(owner)
                .title(request.getTitle())
                .subject(request.getSubject())
                .level(request.getLevel())
                .sourceFileRef(request.getSourceFileRef())
                .parsedContent(request.getParsedContent())
                .build();

        return toResponse(deckRepository.save(deck));
    }

    @Transactional(readOnly = true)
    public DeckResponse getById(UUID id) {
        return toResponse(getEntityById(id));
    }

    @Transactional(readOnly = true)
    public List<DeckResponse> getByOwner(UUID ownerId) {
        return deckRepository.findByOwnerId(ownerId).stream()
                .map(this::toResponse)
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
        return toResponse(deck);
    }

    /**
     * Deletes the deck and every row that references it, children first so no foreign key is violated:
     * battle participants -> battles -> quiz attempts -> questions -> deck.
     */
    @Transactional
    public void delete(UUID deckId, UUID userId) {
        Deck deck = getOwnedEntity(deckId, userId);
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
     * Loads the deck (404 if missing) and checks that {@code userId} owns it (403 otherwise).
     * TEMPORARY: ownership comes from a userId query param until JWT auth replaces it, at which point
     * the user id should come from the authenticated principal instead.
     */
    Deck getOwnedEntity(UUID deckId, UUID userId) {
        Deck deck = getEntityById(deckId);
        if (!deck.getOwner().getId().equals(userId)) {
            throw new ForbiddenException("User " + userId + " does not own deck " + deckId);
        }
        return deck;
    }

    private DeckResponse toResponse(Deck deck) {
        return DeckResponse.builder()
                .id(deck.getId())
                .title(deck.getTitle())
                .subject(deck.getSubject())
                .level(deck.getLevel())
                .sourceFileRef(deck.getSourceFileRef())
                .ownerId(deck.getOwner().getId())
                .canRegenerate(deck.getParsedContent() != null)
                .createdAt(deck.getCreatedAt())
                .build();
    }
}
