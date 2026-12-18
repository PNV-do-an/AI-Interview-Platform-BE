package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.InterviewAnswer;
import com.aiinterview.platform.model.entity.InterviewSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InterviewAnswerRepository extends JpaRepository<InterviewAnswer, Long> {

    List<InterviewAnswer> findBySessionOrderByQuestionIndexAsc(InterviewSession session);

    Optional<InterviewAnswer> findBySessionAndQuestionIndex(InterviewSession session, int questionIndex);

    interface SessionAnswerCount {
        Long getSessionId();
        Long getAnswerCount();
    }

    @Query("select a.session.id as sessionId, count(a) as answerCount from InterviewAnswer a where a.session.id in :sessionIds group by a.session.id")
    List<SessionAnswerCount> countBySessionIds(@Param("sessionIds") List<Long> sessionIds);
}
