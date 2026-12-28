package in.gov.campa.monitoring.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.exception.ApiException;

/**
 * The PARIVESH activity/progress API (getProgresStateDetail) returns very large responses. By default it is called
 * only by APO package generation (state progress sync queued by a generation job). Every other caller - APO works
 * sync, the nightly job, KML division refresh, activity master import - is switched off unless
 * {@code app.campa.progress-api.outside-package-generation=true}.
 */
@Component
public class PariveshProgressGuard {
    public static final String MESSAGE = "The PARIVESH activity API is only called during APO package generation";

    private final boolean outsidePackageGeneration;

    public PariveshProgressGuard(@Value("${app.campa.progress-api.outside-package-generation:false}") boolean outsidePackageGeneration) {
        this.outsidePackageGeneration = outsidePackageGeneration;
    }

    public boolean allowed() {
        return outsidePackageGeneration;
    }

    public void require() {
        if (!outsidePackageGeneration) throw ApiException.badRequest(MESSAGE);
    }
}
