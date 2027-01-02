package com.learn.backend.service;

import com.learn.backend.dto.request.BulkQuestionRequest;
import com.learn.backend.dto.request.QuestionRequest;
import com.learn.backend.dto.response.QuestionResponse;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.Question;
import com.learn.backend.enums.TicketKind;
import com.learn.backend.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QuestionService {

    private final QuestionRepository questionRepository;
    private final DeckService deckService;
    private final GenerationTicketService ticketService;

    /** Owner only. The whole batch is validated first (see {@link QuestionValidation}); nothing is saved if any fails. */
    @Transactional
    public List<QuestionResponse> saveBulk(UUID deckId, UUID userId, BulkQuestionRequest request) {
        Deck deck = deckService.getOwnedEntity(deckId, userId);
        List<QuestionRequest> valid = QuestionValidation.normalizeAndValidate(request.getQuestions());

        List<Question> questions = valid.stream()
                .map(q -> toEntity(q, deck))
                .toList();

        return questionRepository.saveAll(questions).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Replaces all of the deck's questions in one transaction: the old ones are deleted, the new ones
     * inserted. Quiz attempts on the deck are kept; their answersJson is history only. The new questions are
     * validated first, so an invalid batch leaves the old ones in place. The request's REGENERATE ticket, if any,
     * is consumed in the same transaction (only once the questions are valid).
     */
    @Transactional
    public List<QuestionResponse> replaceAll(UUID deckId, UUID userId, BulkQuestionRequest request) {
        Deck deck = deckService.getOwnedEntity(deckId, userId);
        List<QuestionRequest> valid = QuestionValidation.normalizeAndValidate(request.getQuestions());
        ticketService.consumeIfPresent(userId, request.getTicketId(), TicketKind.REGENERATE, deckId,
                "PUT /api/decks/{id}/questions");
        questionRepository.deleteByDeckId(deckId);

        List<Question> questions = valid.stream()
                .map(q -> toEntity(q, deck))
                .toList();

        return questionRepository.saveAll(questions).stream()
                .map(this::toResponse)
                .toList();
    }

    /** Owner only: the response includes correct answers, so battle participants must not read it. */
    @Transactional(readOnly = true)
    public List<QuestionResponse> getByDeck(UUID deckId, UUID userId) {
        deckService.checkOwner(deckId, userId);
        return questionRepository.findByDeckId(deckId).stream()
                .map(this::toResponse)
                .toList();
    }

    private Question toEntity(QuestionRequest request, Deck deck) {
        return Question.builder()
                .deck(deck)
                .questionText(request.getQuestionText())
                .options(request.getOptions())
                .correctAnswer(request.getCorrectAnswer())
                .difficulty(request.getDifficulty())
                .topicTag(request.getTopicTag())
                .build();
    }

    private QuestionResponse toResponse(Question question) {
        return QuestionResponse.builder()
                .id(question.getId())
                .deckId(question.getDeck().getId())
                .questionText(question.getQuestionText())
                .options(question.getOptions())
                .correctAnswer(question.getCorrectAnswer())
                .difficulty(question.getDifficulty())
                .topicTag(question.getTopicTag())
                .build();
    }
}
