package in.gov.campa.monitoring.serviceImpl.apo.sync;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Source of PARIVESH progress responses for one state. The body is handed over as a stream and parsed incrementally,
 * so a response is never materialised in memory. Implementations may call the handler several times (e.g. once per
 * financial year when the "all years" request fails); records repeated across calls are absorbed by the idempotent
 * upsert.
 */
public interface PariveshProgressClient {

    @FunctionalInterface
    interface BodyHandler {
        void handle(InputStream body) throws IOException;
    }

    /**
     * @param complete     every request needed for the full state succeeded (only then may unseen rows be marked stale)
     * @param requests     HTTP requests issued
     * @param failedSlices selections that could not be read (e.g. "2021-2022")
     */
    record FetchResult(boolean complete, int requests, List<String> failedSlices) {}

    FetchResult fetchState(int stateId, BodyHandler handler) throws IOException;
}
