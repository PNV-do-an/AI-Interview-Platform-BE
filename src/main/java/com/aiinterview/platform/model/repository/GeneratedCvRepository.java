package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.GeneratedCv;
import com.aiinterview.platform.model.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GeneratedCvRepository extends JpaRepository<GeneratedCv, Long> {

    List<GeneratedCv> findByCandidateOrderByUpdatedAtDesc(User candidate);

    long countByTemplateId(String templateId);
}