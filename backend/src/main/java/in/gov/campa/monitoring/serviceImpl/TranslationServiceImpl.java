package in.gov.campa.monitoring.serviceImpl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.TranslationEntry;
import in.gov.campa.monitoring.repository.TranslationEntryRepository;
import in.gov.campa.monitoring.service.TranslationService;
import jakarta.annotation.PreDestroy;

/**
 * Translates English portal text into the 22 scheduled Indian languages via Bhashini.
 * Lookup order: in-memory LRU, database cache, then Bhashini (batches of 25, a few in
 * parallel). Texts Bhashini cannot translate are returned unchanged and not cached.
 */
@Service
public class TranslationServiceImpl implements TranslationService {
    private static final Logger log = LoggerFactory.getLogger(TranslationServiceImpl.class);

    static final int MAX_TEXTS = 400;
    static final int MAX_TEXT_LENGTH = 5000;
    private static final int BATCH = 25;
    private static final int MEMORY_ENTRIES = 10_000;
    /** Longer texts are served from the database cache only, so the in-memory cache stays small. */
    private static final int MEMORY_MAX_LENGTH = 500;

    private static final List<Language> LANGUAGES = List.of(
            new Language("en", "English", "English"),
            new Language("hi", "Hindi", "हिन्दी"),
            new Language("as", "Assamese", "অসমীয়া"),
            new Language("bn", "Bengali", "বাংলা"),
            new Language("brx", "Bodo", "बड़ो"),
            new Language("doi", "Dogri", "डोगरी"),
            new Language("gom", "Konkani", "कोंकणी"),
            new Language("gu", "Gujarati", "ગુજરાતી"),
            new Language("kn", "Kannada", "ಕನ್ನಡ"),
            new Language("ks", "Kashmiri", "कश्मीरी"),
            new Language("mai", "Maithili", "मैथिली"),
            new Language("ml", "Malayalam", "മലയാളം"),
            new Language("mni", "Manipuri", "মণিপুরী"),
            new Language("mr", "Marathi", "मराठी"),
            new Language("ne", "Nepali", "नेपाली"),
            new Language("or", "Odia", "ଓଡ଼ିଆ"),
            new Language("pa", "Punjabi", "ਪੰਜਾਬੀ"),
            new Language("sa", "Sanskrit", "संस्कृतम्"),
            new Language("sat", "Santali", "ᱥᱟᱱᱛᱟᱲᱤ"),
            new Language("sd", "Sindhi", "سنڌي"),
            new Language("ta", "Tamil", "தமிழ்"),
            new Language("te", "Telugu", "తెలుగు"),
            new Language("ur", "Urdu", "اردو"));

    private final TranslationEntryRepository repo;
    private final BhashiniClient bhashini;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Map<String, String> memory = Collections.synchronizedMap(new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MEMORY_ENTRIES;
        }
    });

    /** How long a request waits for Bhashini; slower batches finish in the background and are cached. */
    private final long budgetMs;

    public TranslationServiceImpl(TranslationEntryRepository repo, BhashiniClient bhashini,
            @org.springframework.beans.factory.annotation.Value("${app.bhashini.request-budget-ms:4000}") long budgetMs) {
        this.repo = repo;
        this.bhashini = bhashini;
        this.budgetMs = budgetMs;
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }

    @Override
    public List<Language> languages() {
        return LANGUAGES;
    }

    @Override
    public TranslateResult translate(TranslateRequest request) {
    	log.info("from translate() method");
        if (request == null || request.targetLanguage() == null) throw ApiException.badRequest("targetLanguage is required");
        String lang = request.targetLanguage().trim().toLowerCase();
        if (LANGUAGES.stream().noneMatch(l -> l.code().equals(lang))) {
            throw ApiException.badRequest("Unsupported language: " + request.targetLanguage());
        }
        List<String> texts = request.texts() == null ? List.of() : request.texts();
        if (texts.size() > MAX_TEXTS) throw ApiException.badRequest("At most " + MAX_TEXTS + " texts per request");
        if (lang.equals("en") || texts.isEmpty()) return new TranslateResult(lang, texts, true);

        Map<String, String> found = new HashMap<>();
        LinkedHashSet<String> missing = new LinkedHashSet<>();
        for (String t : texts) {
            if (t == null || t.isBlank()) continue;
            if (t.length() > MAX_TEXT_LENGTH) throw ApiException.badRequest("Text longer than " + MAX_TEXT_LENGTH + " characters");
            String hit = memory.get(key(lang, t));
            if (hit != null) found.put(t, hit);
            else missing.add(t);
        }
        if (!missing.isEmpty()) loadFromDatabase(lang, missing, found);
        boolean complete = true;
        if (!missing.isEmpty()) complete = fetchFromBhashini(lang, new ArrayList<>(missing), found);

        List<String> out = texts.stream().map(t -> t == null ? null : found.getOrDefault(t, t)).toList();
        return new TranslateResult(lang, out, complete);
    }

    private void loadFromDatabase(String lang, LinkedHashSet<String> missing, Map<String, String> found) {
        Map<String, String> byHash = new HashMap<>();
        for (String t : missing) byHash.put(hash(t), t);
        for (TranslationEntry e : repo.findByLangAndSourceHashIn(lang, byHash.keySet())) {
            String src = byHash.get(e.getSourceHash());
            if (src == null || !src.equals(e.getSourceText())) continue;
            found.put(src, e.getTargetText());
            remember(lang, src, e.getTargetText());
            missing.remove(src);
        }
    }

    private boolean fetchFromBhashini(String lang, List<String> missing, Map<String, String> found) {
        if (!bhashini.enabled()) return false;
        List<CompletableFuture<Map<String, String>>> calls = new ArrayList<>();
        for (int i = 0; i < missing.size(); i += BATCH) {
            List<String> batch = List.copyOf(missing.subList(i, Math.min(missing.size(), i + BATCH)));
            // each batch caches its own result, also when it completes after the request has already answered
            calls.add(CompletableFuture.supplyAsync(() -> callBatch(lang, batch), pool).thenApply(result -> {
                List<TranslationEntry> fresh = new ArrayList<>();
                for (Map.Entry<String, String> r : result.entrySet()) {
                    remember(lang, r.getKey(), r.getValue());
                    fresh.add(new TranslationEntry(lang, hash(r.getKey()), r.getKey(), r.getValue()));
                }
                persist(fresh);
                return result;
            }));
        }
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(budgetMs);
        int translated = 0;
        for (CompletableFuture<Map<String, String>> call : calls) {
            try {
                Map<String, String> result = call.get(Math.max(0, deadline - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
                found.putAll(result);
                translated += result.size();
            } catch (java.util.concurrent.TimeoutException slow) {
                // still running: the caller gets the English text now and the translation on its next request
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.ExecutionException failed) {
                log.warn("Bhashini translation to {} failed: {}", lang, failed.getCause() == null ? failed : failed.getCause().getMessage());
            }
        }
        return translated >= missing.size();
    }

    private void remember(String lang, String text, String translated) {
        if (text.length() <= MEMORY_MAX_LENGTH) memory.put(key(lang, text), translated);
    }

    private Map<String, String> callBatch(String lang, List<String> batch) {
        try {
            List<String> targets = bhashini.translate(lang, batch);
            Map<String, String> out = new HashMap<>();
            for (int i = 0; i < batch.size(); i++) {
                String target = targets.get(i);
                if (target != null && !target.isBlank()) out.put(batch.get(i), target);
            }
            return out;
        } catch (Exception e) {
            log.warn("Bhashini translation to {} failed for {} text(s): {}", lang, batch.size(), e.getMessage());
            return Map.of();
        }
    }

    private void persist(List<TranslationEntry> fresh) {
        if (fresh.isEmpty()) return;
        try {
            repo.saveAll(fresh);
        } catch (RuntimeException race) {
            // Another request cached some of these at the same time - save the rest one by one
            // (fresh instances: the failed batch may have left generated ids on the old ones).
            for (TranslationEntry e : fresh) {
                try {
                    repo.save(new TranslationEntry(e.getLang(), e.getSourceHash(), e.getSourceText(), e.getTargetText()));
                } catch (RuntimeException ignored) {
                    // already cached
                }
            }
        }
    }

    private static String key(String lang, String text) {
        return lang + '\u0000' + text;
    }

    static String hash(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
