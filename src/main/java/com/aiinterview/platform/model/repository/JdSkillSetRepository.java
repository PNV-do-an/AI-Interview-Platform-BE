package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.JdSkillSet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface JdSkillSetRepository extends JpaRepository<JdSkillSet, Long> {

    Optional<JdSkillSet> findByJobId(Long jobId);

    List<JdSkillSet> findByJobIdIn(Collection<Long> jobIds);
}
