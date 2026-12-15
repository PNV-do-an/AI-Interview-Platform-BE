package com.aiinterview.platform.service.ai;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ForbiddenException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.entity.*;
import com.aiinterview.platform.model.enums.*;
import com.aiinterview.platform.model.repository.*;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Server-owned evaluations. AI calls never run inside a database transaction. */
@Service
@RequiredArgsConstructor
public class AvatarArchetypeEvaluationService {
    public static final String VERSION = "archetype-v1";
    public static final String SOURCE = "SERVER_ARCHETYPE_RUBRIC";
    private static final int MAX_TURNS = 40;
    private final InterviewSessionRepository sessions;
    private final InterviewAnswerRepository answers;
    private final InterviewReportRepository reports;
    private final AIQuestionService ai;
    private final ObjectMapper mapper;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void finish(User candidate, Long sessionId) {
        if (!inFlight.add(sessionId)) throw new BadRequestException("Session evaluation already in progress");
        try {
            Snapshot snapshot = new TransactionTemplate(transactionManager)
                    .execute(tx -> snapshot(owned(candidate, sessionId, false)));
            // Completed sessions are historical records, including legacy auto reports.
            if (snapshot.completed()) return;
            List<TurnEvaluation> evaluated = evaluate(snapshot);
            new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                // OSIV may retain entities read before the long AI call; force a fresh locked read.
                entityManager.clear();
                InterviewSession session = owned(candidate, sessionId, true);
                if (session.getStatus() == InterviewSessionStatus.COMPLETED) return;
                if (!snapshot.equals(snapshot(session))) {
                    throw new BadRequestException("Answers changed during evaluation; finish the session again");
                }
                if (reports.findBySession(session).isPresent()) {
                    throw new BadRequestException("Session already has an immutable report");
                }
                persist(session, evaluated);
            });
        } finally {
            inFlight.remove(sessionId);
        }
    }

    private InterviewSession owned(User candidate, Long id, boolean lock) {
        InterviewSession session = (lock ? sessions.findByIdForUpdate(id) : sessions.findById(id))
                .orElseThrow(() -> new ResourceNotFoundException("Interview session not found"));
        if (!Objects.equals(session.getCandidate().getId(), candidate.getId())) {
            throw new ForbiddenException("Session belongs to another candidate");
        }
        if (session.getMode() != InterviewMode.AVATAR) throw new BadRequestException("AVATAR session required");
        return session;
    }

    private Snapshot snapshot(InterviewSession session) {
        List<Turn> turns = answers.findBySessionOrderByQuestionIndexAsc(session).stream()
                .map(a -> new Turn(a.getId(), a.getQuestionIndex(), a.getQuestion(), a.getAnswerText(),
                        a.getConfirmedAt(), a.getDurationSec(), a.getEvaluationJson())).toList();
        if (turns.size() > MAX_TURNS) throw new BadRequestException("Too many avatar turns");
        List<Seed> seeds = session.getQuestions().stream()
                .map(q -> new Seed(q.getQuestion(), q.getArchetype(), q.getSourceQuestionId())).toList();
        return new Snapshot(session.getStatus() == InterviewSessionStatus.COMPLETED, seeds, turns);
    }

    List<TurnEvaluation> evaluate(Snapshot snapshot) {
        List<TurnEvaluation> result = new ArrayList<>();
        for (Turn turn : snapshot.turns()) {
            if (turn.confirmedAt() == null) continue;
            List<Seed> matching = snapshot.seeds().stream()
                    .filter(s -> Objects.equals(s.question(), turn.question())).toList();
            // Duplicate text with conflicting metadata cannot establish a trusted seed identity.
            Seed seed = matching.size() == 1 ? matching.get(0) : null;
            QuestionArchetype archetype = seed == null ? null : seed.archetype();
            Long sourceId = seed == null ? null : seed.sourceQuestionId();
            if (archetype == null) {
                try {
                    archetype = ai.classifyArchetype(turn.question());
                } catch (RuntimeException failure) {
                    result.add(new TurnEvaluation(turn.id(), turn.index(), sourceId, null,
                            "UNKNOWN_ARCHETYPE", null));
                    continue;
                }
            }
            if (archetype == null) {
                result.add(new TurnEvaluation(turn.id(), turn.index(), sourceId, null, "UNKNOWN_ARCHETYPE", null));
                continue;
            }
            try {
                AnswerEvaluationResponse evaluation = ai.evaluateAnswer(archetype, turn.question(), null, null, turn.answer());
                if (!valid(evaluation, archetype)) throw new IllegalStateException("Incomplete rubric evaluation");
                result.add(new TurnEvaluation(turn.id(), turn.index(), sourceId, archetype.name(), "SCORED", evaluation));
            } catch (RuntimeException failure) {
                result.add(new TurnEvaluation(turn.id(), turn.index(), sourceId, archetype.name(), "EVALUATION_FAILED", null));
            }
        }
        return List.copyOf(result);
    }

    private static boolean valid(AnswerEvaluationResponse e, QuestionArchetype archetype) {
        return e != null && e.getScore() != null && Double.isFinite(e.getScore())
                && e.getScore() >= 0 && e.getScore() <= 10
                && archetype.name().equals(e.getRubricArchetype())
                && e.getRubricRevision() != null && e.getRubricSnapshot() != null
                && !e.getRubricSnapshot().isBlank() && e.getCriteria() != null && !e.getCriteria().isEmpty();
    }

    private void persist(InterviewSession session, List<TurnEvaluation> evaluated) {
        Map<Long, InterviewAnswer> byId = new HashMap<>();
        answers.findBySessionOrderByQuestionIndexAsc(session).forEach(a -> byId.put(a.getId(), a));
        for (TurnEvaluation item : evaluated) {
            InterviewAnswer answer = byId.get(item.answerId());
            answer.recordEvaluation(json(item));
            if (item.evaluation() != null) {
                answer.setScore((int) Math.round(item.evaluation().getScore() * 10));
                String feedback = item.evaluation().getFeedback();
                answer.setFeedback(feedback == null ? null : feedback.substring(0, Math.min(2000, feedback.length())));
            } else {
                answer.setScore(null);
                answer.setFeedback(null);
            }
        }
        answers.saveAll(byId.values());
        Integer overall = overall(evaluated);
        InterviewReport report = InterviewReport.builder().session(session).rubricVersion(VERSION)
                .source(SOURCE).status(status(evaluated)).overallScore(overall)
                .evaluationsJson(json(evaluated)).build();
        reports.save(report);
        session.setOverallScore(overall);
        session.setStatus(InterviewSessionStatus.COMPLETED);
        session.setCompletedAt(LocalDateTime.now());
        sessions.save(session);
    }

    /** Average successful scores on 0..10, normalized to 0..100; unscored turns are excluded. */
    static Integer overall(List<TurnEvaluation> evaluated) {
        return evaluated.stream().filter(e -> e.evaluation() != null)
                .mapToDouble(e -> e.evaluation().getScore() * 10).average()
                .stream().mapToObj(value -> (int) Math.round(value)).findFirst().orElse(null);
    }

    static String status(List<TurnEvaluation> evaluated) {
        if (evaluated.isEmpty()) return "NO_CONFIRMED_ANSWERS";
        long scored = evaluated.stream().filter(e -> e.evaluation() != null).count();
        return scored == 0 ? "UNSCORED" : scored == evaluated.size() ? "SCORED" : "PARTIALLY_SCORED";
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Could not persist avatar evaluation", e); }
    }

    record Turn(Long id, int index, String question, String answer, LocalDateTime confirmedAt,
                Integer durationSec, String evaluationJson) {}
    record Seed(String question, QuestionArchetype archetype, Long sourceQuestionId) {}
    record Snapshot(boolean completed, List<Seed> seeds, List<Turn> turns) {}
    public record TurnEvaluation(Long answerId, int questionIndex, Long sourceQuestionId, String archetype,
                                 String status, AnswerEvaluationResponse evaluation) {}
}
