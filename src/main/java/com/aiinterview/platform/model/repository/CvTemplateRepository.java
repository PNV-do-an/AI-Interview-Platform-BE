package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.CvTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CvTemplateRepository extends JpaRepository<CvTemplate, String> {

    List<CvTemplate> findByActiveTrueOrderBySortOrderAscNameAsc();

    List<CvTemplate> findAllByOrderBySortOrderAscNameAsc();
}
