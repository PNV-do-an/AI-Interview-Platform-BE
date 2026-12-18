package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.InterviewReport;
import com.aiinterview.platform.model.entity.InterviewSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InterviewReportRepository extends JpaRepository<InterviewReport, Long> {

    Optional<InterviewReport> findBySession(InterviewSession session);

    /** Independent averages keep partially scored legacy reports useful without inventing values. */
    @Query("select new com.aiinterview.platform.model.dto.response.InterviewCompetencyScoresResponse("
            + "avg(r.chuyenMon), avg(r.duAn), avg(r.tuDuy), avg(r.truyenDat)) "
            + "from InterviewReport r where r.session.candidate.id = :candidateId "
            + "and r.session.completedAt is not null")
    com.aiinterview.platform.model.dto.response.InterviewCompetencyScoresResponse
            averageCompetenciesForCandidate(@Param("candidateId") Long candidateId);

    /**
     * DELETE tập hợp con theo session để xóa phiên không phải đọc từng dòng report lên
     * persistence context; @Modifying là bắt buộc vì đây là @Query kiểu delete.
     */
    @Modifying(clearAutomatically = true)
    @Query("delete from InterviewReport r where r.session = :session")
    void deleteBySession(@Param("session") InterviewSession session);
}
