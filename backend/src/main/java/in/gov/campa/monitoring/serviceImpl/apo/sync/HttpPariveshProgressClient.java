package in.gov.campa.monitoring.serviceImpl.apo.sync;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.serviceImpl.CampaWorkServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * PARIVESH getProgresStateDetail client (same endpoint and parameters as the existing CAMPA works sync). The state is
 * requested for all financial years in one call; PARIVESH answers HTTP 500 for some large states, in which case each
 * financial year since 2018-2019 is requested separately. Bodies are streamed to the handler.
 */
@Slf4j
@Component
public class HttpPariveshProgressClient implements PariveshProgressClient {
    private final AppProperties app;
    private final RestClient http;

    public HttpPariveshProgressClient(AppProperties app, ApoProperties props) {
        this.app = app;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(props.sync().connectTimeoutSeconds()));
        f.setReadTimeout(Duration.ofMinutes(props.sync().readTimeoutMinutes()));
        this.http = RestClient.builder().requestFactory(f).build();
    }

    @Override
    public FetchResult fetchState(int stateId, BodyHandler handler) throws IOException {
        int[] requests = { 0 };
        try {
            get(url(stateId, ""), handler, requests);
            return new FetchResult(true, requests[0], List.of());
        } catch (RuntimeException | IOException all) {
            log.info("PARIVESH progress state {} (all years) failed: {}; fetching year by year", stateId, all.getMessage());
        }
        List<String> years = CampaWorkServiceImpl.finYearsSince2018();
        List<String> failed = new ArrayList<>();
        for (String fy : years) {
            try {
                get(url(stateId, fy), handler, requests);
            } catch (RuntimeException | IOException ex) {
                log.warn("PARIVESH progress state {} {} failed: {}", stateId, fy, ex.getMessage());
                failed.add(fy);
            }
        }
        if (failed.size() == years.size()) {
            throw new IOException("PARIVESH progress API failed for every financial year of state " + stateId);
        }
        return new FetchResult(failed.isEmpty(), requests[0], failed);
    }

    private void get(String url, BodyHandler handler, int[] requests) throws IOException {
        requests[0]++;
        try {
            http.get().uri(url).exchange((req, res) -> {
                if (!res.getStatusCode().is2xxSuccessful()) throw new IOException("HTTP " + res.getStatusCode().value());
                handler.handle(res.getBody());
                return null;
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private String url(int stateId, String fy) {
        return UriComponentsBuilder.fromUriString(app.campa().progressUrl())
                .queryParam("state_id", stateId).queryParam("div_id", 0).queryParam("fin_year", fy)
                .queryParam("work_type", 0).queryParam("unit", 0).queryParam("sub_activity", 0).queryParam("activity", 0)
                .toUriString();
    }
}
