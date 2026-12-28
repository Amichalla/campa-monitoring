package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.FormTemplate;

public interface FormTemplateRepository extends JpaRepository<FormTemplate, Long> {
    List<FormTemplate> findByCurrentTrueOrderByNameAsc();

    List<FormTemplate> findByCurrentTrueAndPublishedTrueAndActivityIdOrderByNameAsc(Long activityId);

    List<FormTemplate> findByCurrentTrueAndActivityIdOrderByNameAsc(Long activityId);

    List<FormTemplate> findByFormKeyOrderByVersionDesc(String formKey);

    boolean existsByActivityIdAndCurrentTrue(Long activityId);
}
