package in.gov.campa.monitoring.service;

import java.util.List;

/** Whole-site translation of portal text through Bhashini, with a persistent cache. */
public interface TranslationService {

    record Language(String code, String label, String nativeName) {}

    record TranslateRequest(String targetLanguage, List<String> texts) {}

    /**
     * @param translations same order and size as the request texts
     * @param complete     false when Bhashini could not translate some texts (they are returned unchanged)
     */
    record TranslateResult(String targetLanguage, List<String> translations, boolean complete) {}

    List<Language> languages();

    TranslateResult translate(TranslateRequest request);
}
