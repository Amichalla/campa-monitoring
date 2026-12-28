package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.TranslationEntry;

public interface TranslationEntryRepository extends JpaRepository<TranslationEntry, Long> {
    List<TranslationEntry> findByLangAndSourceHashIn(String lang, Collection<String> sourceHashes);
}
